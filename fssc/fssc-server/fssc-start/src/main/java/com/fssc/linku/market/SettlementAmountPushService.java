package com.fssc.linku.market;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fssc.common.exception.BizException;
import com.fssc.sharing.entity.SupplierRecon;
import com.fssc.sharing.mapper.SupplierReconMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 权威金额回传（FSSC → 商超版）。
 *
 * <h3>金额口径（方案 A：只认 AP）</h3>
 * <ul>
 *   <li>{@code settlementAmount} = {@code linku_ap_amount}（绑定阶段按商超申报单号集合复算的 FSSC 真值）；</li>
 *   <li>{@code invoiceAmount} = {@code linku_ap_amount + linku_ar_expense_amount}（AR 部分为商超申报，FSSC 不背书）；</li>
 *   <li>两者都不在此处重新推导 —— 绑定后即锁定，回传只是把已固化的值发出去。</li>
 * </ul>
 *
 * <h3>触发与失败</h3>
 * <ul>
 *   <li>只在对账单 {@code status=CONFIRMED} 时推送；未确认的绑定停在 {@code BOUND}。</li>
 *   <li>失败写 {@code linku_push_status=FAILED} + 错误摘要 + 次数，<b>不改动任何金额</b>，
 *       由内部角色「重推」或下一次状态推进再试。</li>
 *   <li>推送在事务提交后执行（{@link #pushAfterCommit}），避免 HTTP 往返占着数据库事务；
 *       推送本身用 {@code REQUIRES_NEW} 独立提交，失败也不会回滚业务单据。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SettlementAmountPushService {

    private static final String CONFIRMED = "CONFIRMED";
    private static final int ERROR_MAX = 500;

    private final SupplierReconMapper reconMapper;
    private final LinkuMarketOpenClient client;
    private final ObjectMapper objectMapper;

    /**
     * 执行一次回传（独立事务）。成功/失败都会落状态，异常向上抛给手工重推的调用方。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public Map<String, Object> push(Long stmtId) {
        SupplierRecon stmt = reconMapper.selectById(stmtId);
        if (stmt == null) {
            throw new BizException(404, "对账单不存在：" + stmtId);
        }
        if (stmt.getLinkuReconId() == null) {
            return skipped(stmt, "未绑定商超统一结算单");
        }
        if (!CONFIRMED.equals(stmt.getStatus())) {
            return skipped(stmt, "对账单状态为 " + stmt.getStatus() + "，金额尚未锁定");
        }
        BigDecimal apAmount = stmt.getLinkuApAmount();
        if (apAmount == null) {
            return skipped(stmt, "绑定未固化 AP 权威额");
        }
        BigDecimal arExpense = stmt.getLinkuArExpenseAmount() == null
                ? BigDecimal.ZERO : stmt.getLinkuArExpenseAmount();
        BigDecimal invoiceAmount = apAmount.add(arExpense);
        String payloadJson = buildPayload(stmt, apAmount, invoiceAmount);

        try {
            Map<String, Object> data = client.registerSettlementAmountResult(
                    stmt.getLinkuReconId(), apAmount, invoiceAmount, stmt.getReconNo(), payloadJson);
            markSuccess(stmt, invoiceAmount);
            log.info("[商超回传] 成功 stmtId={} stmtNo={} reconId={} settlement={} invoice={}",
                    stmt.getId(), stmt.getReconNo(), stmt.getLinkuReconId(),
                    apAmount.toPlainString(), invoiceAmount.toPlainString());
            Map<String, Object> out = result(stmt, "PUSHED", null);
            out.putAll(data);
            return out;
        } catch (RuntimeException ex) {
            markFailure(stmt, ex.getMessage());
            log.error("[商超回传] 失败 stmtId={} stmtNo={} reconId={} err={}",
                    stmt.getId(), stmt.getReconNo(), stmt.getLinkuReconId(), ex.getMessage());
            throw ex;
        }
    }

    /**
     * 事务提交后再推送：HTTP 往返不占用数据库事务，且失败不影响已提交的业务单据。
     *
     * <p>没有活动事务时直接推送（例如人工重推入口本身不在事务里）。</p>
     */
    public void pushAfterCommit(Long stmtId) {
        if (stmtId == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    pushQuietly(stmtId);
                }
            });
            return;
        }
        pushQuietly(stmtId);
    }

    /** 静默推送：失败只记状态与日志，不向调用方抛（用于被动触发点）。 */
    public void pushQuietly(Long stmtId) {
        try {
            push(stmtId);
        } catch (RuntimeException ex) {
            log.warn("[商超回传] 被动触发失败（状态已记录，可手工重推）stmtId={} err={}",
                    stmtId, ex.getMessage());
        }
    }

    // ==================== 内部 ====================

    /**
     * 权威来源原始报文。对端会校验 {@code totalAmount/jykpTotalAmount} 与登记金额逐分一致，
     * 因此这两个字段是契约的一部分，不能省略或改名。
     */
    private String buildPayload(SupplierRecon stmt, BigDecimal settlement, BigDecimal invoice) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("source", "FSSC");
        payload.put("stmtId", stmt.getId());
        payload.put("stmtNo", stmt.getReconNo());
        payload.put("supplierId", stmt.getSupplierId());
        payload.put("period", stmt.getPeriod());
        payload.put("totalAmount", settlement);
        payload.put("jykpTotalAmount", invoice);
        payload.put("pushedAt", LocalDateTime.now().toString());
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new BizException(500, "权威金额报文序列化失败：" + e.getMessage());
        }
    }

    private void markSuccess(SupplierRecon stmt, BigDecimal invoiceAmount) {
        SupplierRecon upd = new SupplierRecon();
        upd.setId(stmt.getId());
        upd.setLinkuPushStatus(SupplierRecon.LINKU_PUSH_PUSHED);
        upd.setLinkuPushTime(LocalDateTime.now());
        upd.setLinkuPushError(null);
        upd.setLinkuPushTryCount((stmt.getLinkuPushTryCount() == null ? 0 : stmt.getLinkuPushTryCount()) + 1);
        reconMapper.updateById(upd);

        stmt.setLinkuPushStatus(SupplierRecon.LINKU_PUSH_PUSHED);
        stmt.setLinkuPushTime(upd.getLinkuPushTime());
        stmt.setLinkuPushError(null);
        stmt.setLinkuPushTryCount(upd.getLinkuPushTryCount());
    }

    private void markFailure(SupplierRecon stmt, String error) {
        SupplierRecon upd = new SupplierRecon();
        upd.setId(stmt.getId());
        upd.setLinkuPushStatus(SupplierRecon.LINKU_PUSH_FAILED);
        upd.setLinkuPushError(truncate(error));
        upd.setLinkuPushTryCount((stmt.getLinkuPushTryCount() == null ? 0 : stmt.getLinkuPushTryCount()) + 1);
        reconMapper.updateById(upd);

        stmt.setLinkuPushStatus(SupplierRecon.LINKU_PUSH_FAILED);
        stmt.setLinkuPushError(upd.getLinkuPushError());
        stmt.setLinkuPushTryCount(upd.getLinkuPushTryCount());
    }

    private Map<String, Object> skipped(SupplierRecon stmt, String reason) {
        log.info("[商超回传] 跳过 stmtId={} reason={}", stmt.getId(), reason);
        Map<String, Object> out = result(stmt, "SKIPPED", null);
        out.put("reason", reason);
        return out;
    }

    private Map<String, Object> result(SupplierRecon stmt, String pushResult, String error) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("stmtId", stmt.getId());
        out.put("stmtNo", stmt.getReconNo());
        out.put("reconId", stmt.getLinkuReconId());
        out.put("pushResult", pushResult);
        out.put("pushStatus", stmt.getLinkuPushStatus());
        out.put("tryCount", stmt.getLinkuPushTryCount());
        if (error != null) {
            out.put("error", error);
        }
        return out;
    }

    private static String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= ERROR_MAX ? value : value.substring(0, ERROR_MAX);
    }
}
