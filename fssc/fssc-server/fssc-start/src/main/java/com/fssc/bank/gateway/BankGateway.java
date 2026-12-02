package com.fssc.bank.gateway;

import java.math.BigDecimal;
import java.util.List;

/**
 * 银企直联网关接口（可插拔）。
 * <ul>
 *   <li>默认实现 DefaultBankGateway：模拟银行处理（演示/离线可跑）</li>
 *   <li>生产实现 HttpBankGateway：对接银行银企直联 HTTP 接口（配置 fssc.bank.gateway 切换）</li>
 * </ul>
 * 业务层（PayBatchService）只依赖本接口，银行切换零侵入。
 */
public interface BankGateway {

    /** 提交付款批次明细，返回各笔结果 */
    BankResult submitBatch(String batchNo, List<PayItem> items);

    /** 付款项（收款人/账户/金额） */
    record PayItem(String payeeName, String bankName, String bankAccount,
                   BigDecimal amount, String postscript) {
    }

    /**
     * 查询付款结果（OPT-34 异步闭环扩展点）。
     *
     * <p><b>default 实现保持 mock 行为</b>：返回 {@code state=QUERYING}（继续查），
     * 不触发任何收尾。真实银行网关覆写本方法，返回 PAID/FAILED 及银行流水响应。
     * 同步模式（默认）下本方法根本不被调用，零回归。</p>
     *
     * @param batchNo  批次号
     * @param requestNo 提交时的银行请求号/流水号
     * @return 查询结果，state: QUERYING/PAID/FAILED
     */
    default QueryResult queryStatus(String batchNo, String requestNo) {
        return new QueryResult("QUERYING", null, "默认网关无异步查询能力，保持待查");
    }

    /** 异步查询结果 */
    record QueryResult(String state, String bankSerial, String resp) {
    }
}
