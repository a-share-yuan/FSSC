package com.fssc.bank.async;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fssc.bank.async.entity.BankAsyncRequest;
import com.fssc.bank.async.mapper.BankAsyncRequestMapper;
import com.fssc.framework.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 银企异步闭环服务（OPT-34）。默认关闭，不改同步付款主链。
 *
 * <p><b>开关</b>：{@code fssc.bank.async.enabled}，缺省 false（同步主链逐字不变）。
 * <b>幂等</b>：入队按 batchNo:subSeq 唯一键，重复提交被拒绝=不重复扣账。
 * <b>上下文</b>：入队在业务线程（有上下文），领取/更新在调度线程（无上下文），后者用 runIgnoreTenant。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BankAsyncService {

    public static final String ST_QUERYING = "QUERYING";
    public static final String ST_PAID = "PAID";
    public static final String ST_FAILED = "FAILED";
    public static final String ST_DEAD = "DEAD";
    public static final int MAX_ATTEMPTS = 20;

    private final BankAsyncRequestMapper mapper;

    @Value("${fssc.bank.async.enabled:false}")
    private boolean asyncEnabled;

    public boolean isEnabled() {
        return asyncEnabled;
    }

    /** 异步模式是否应对某批生效（总开关；预留按客户/按通道细粒度） */
    public boolean shouldUseAsync() {
        return asyncEnabled;
    }

    /** 入队（业务同事务调用；幂等键唯一，重复入队吞掉不报错） */
    public void enqueue(Long batchId, String batchNo, Integer subSeq, String requestNo) {
        if (!asyncEnabled) {
            return; // 同步模式一行不写
        }
        BankAsyncRequest row = new BankAsyncRequest();
        row.setBatchId(batchId);
        row.setBatchNo(batchNo);
        row.setSubBatchSeq(subSeq);
        row.setIdempotencyKey(batchNo + ":" + (subSeq == null ? "M" : subSeq));
        row.setRequestNo(requestNo);
        row.setQueryState(ST_QUERYING);
        row.setAttempts(0);
        try {
            mapper.insert(row);
            log.info("[银企异步] 入队 batch={} sub={} key={}", batchNo, subSeq, row.getIdempotencyKey());
        } catch (Exception e) {
            // 唯一键冲突=重复提交，幂等吞掉；其它异常也只记日志，不回滚付款主链
            log.warn("[银企异步] 入队跳过（疑似重复） batch={} err={}", batchNo, e.getMessage());
        }
    }

    /** 调度线程领取待查行（跨租户） */
    public List<BankAsyncRequest> claimBatch(int limit, LocalDateTime now) {
        Object[] h = new Object[1];
        TenantContext.runIgnoreTenant(() -> h[0] = mapper.selectList(new LambdaQueryWrapper<BankAsyncRequest>()
                .eq(BankAsyncRequest::getQueryState, ST_QUERYING)
                .and(w -> w.isNull(BankAsyncRequest::getNextQueryAt)
                        .or().le(BankAsyncRequest::getNextQueryAt, now))
                .orderByAsc(BankAsyncRequest::getId)
                .last("limit " + Math.max(limit, 1))));
        @SuppressWarnings("unchecked")
        List<BankAsyncRequest> rows = (List<BankAsyncRequest>) h[0];
        return rows == null ? List.of() : rows;
    }

    /** 记录一次查询结果（跨租户更新） */
    public void updateResult(BankAsyncRequest row, String state, String bankResp, int attempts, LocalDateTime nextQuery) {
        BankAsyncRequest u = new BankAsyncRequest();
        u.setId(row.getId());
        u.setQueryState(state);
        u.setLastBankResp(bankResp == null ? null :
                (bankResp.length() > 1000 ? bankResp.substring(0, 1000) : bankResp));
        u.setAttempts(attempts);
        u.setNextQueryAt(nextQuery);
        if (ST_PAID.equals(state) || ST_FAILED.equals(state) || ST_DEAD.equals(state)) {
            u.setFinishTime(LocalDateTime.now());
        }
        TenantContext.runIgnoreTenant(() -> mapper.updateById(u));
    }
}
