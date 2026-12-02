package com.fssc.bank.async;

import com.fssc.bank.gateway.BankGateway;
import com.fssc.bank.async.entity.BankAsyncRequest;
import com.fssc.framework.job.JobHeartbeatService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 银企异步结果轮询 Job（OPT-34）。默认关闭（BankAsyncService.isEnabled=false 时零查询）。
 *
 * <p><b>职责边界（严格）</b>：本 Job 只做「调银行查状态 → 更新 op_bank_async_request 查询态」，
 * 到 PAID/FAILED 终态即停止轮询并留痕。<b>不</b>直接回写付款批次付讫/扣账户余额/出凭证——
 * 那段收尾逻辑与同步主链共用几十行，须在专门资金窗里抽取复用并做反置探针
 * （重发不重复扣账）后接线，避免在批量改造中贸然改资金主链。</p>
 *
 * <p>失败退避 2/4/8… 秒，MAX_ATTEMPTS(20) 次仍 QUERYING 转 DEAD（不静默丢弃，可查表人工处置）。
 * 整轮包在 {@link JobHeartbeatService#run} 里，心跳可查。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BankAsyncQueryJob {

    public static final String JOB_NAME = "BankAsyncQueryJob";
    private static final int BATCH_LIMIT = 100;

    private final BankAsyncService service;
    private final BankGateway bankGateway;
    private final JobHeartbeatService jobHeartbeatService;

    private final AtomicBoolean inFlight = new AtomicBoolean(false);

    @Scheduled(fixedDelay = 10000, initialDelay = 60000)
    public void tick() {
        if (!service.isEnabled()) {
            return; // 默认关闭：零查询、零写入
        }
        if (!inFlight.compareAndSet(false, true)) {
            return;
        }
        try {
            jobHeartbeatService.run(JOB_NAME, this::queryOnce);
        } catch (Exception ex) {
            log.error("{} 提交异常", JOB_NAME, ex);
        } finally {
            inFlight.set(false);
        }
    }

    private void queryOnce() {
        List<BankAsyncRequest> batch = service.claimBatch(BATCH_LIMIT, LocalDateTime.now());
        if (batch == null || batch.isEmpty()) {
            return;
        }
        for (BankAsyncRequest row : batch) {
            try {
                BankGateway.QueryResult r = bankGateway.queryStatus(row.getBatchNo(), row.getRequestNo());
                int attempts = (row.getAttempts() == null ? 0 : row.getAttempts()) + 1;
                String state = r == null || r.state() == null ? BankAsyncService.ST_QUERYING : r.state();
                if (BankAsyncService.ST_PAID.equals(state) || BankAsyncService.ST_FAILED.equals(state)) {
                    service.updateResult(row, state, r.resp(), attempts, null);
                    log.info("[银企异步] 批次 {} 查询终态 {} serial={}", row.getBatchNo(), state, r.bankSerial());
                } else if (attempts >= BankAsyncService.MAX_ATTEMPTS) {
                    service.updateResult(row, BankAsyncService.ST_DEAD,
                            "查询超上限未得终态", attempts, null);
                    log.error("[银企异步] 批次 {} 转死信（查询 {} 次未得终态）", row.getBatchNo(), attempts);
                } else {
                    long backoff = Math.min(1L << Math.min(attempts, 6), 3600L);
                    service.updateResult(row, BankAsyncService.ST_QUERYING,
                            r == null ? null : r.resp(), attempts,
                            LocalDateTime.now().plusSeconds(backoff));
                }
            } catch (Exception ex) {
                // 单条查询失败不影响同批其余：退避重试
                int attempts = (row.getAttempts() == null ? 0 : row.getAttempts()) + 1;
                log.warn("[银企异步] 批次 {} 查询异常 attempts={} err={}", row.getBatchNo(), attempts, ex.getMessage());
                service.updateResult(row, BankAsyncService.ST_QUERYING, ex.getMessage(), attempts,
                        LocalDateTime.now().plusSeconds(Math.min(1L << Math.min(attempts, 6), 3600L)));
            }
        }
    }
}
