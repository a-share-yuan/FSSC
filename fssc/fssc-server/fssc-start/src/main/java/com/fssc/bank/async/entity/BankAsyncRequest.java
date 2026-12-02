package com.fssc.bank.async.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 银企异步查询请求（op_bank_async_request，带 tenant_id）。OPT-34。
 *
 * <p>异步模式下每批付款提交银行后落一行，由 BankAsyncQueryJob 轮询银行结果回写。
 * 幂等键 = batchNo:subSeq，重发不会产生重复扣账（唯一键保证）。
 * <b>默认关闭</b>：同步主链（submitBatch 后立即扣款/回写付讫/出证）逐字不变，
 * 本表在异步模式启用前一行不写。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("op_bank_async_request")
public class BankAsyncRequest extends TenantAuditBase {

    private static final long serialVersionUID = 1L;

    private Long batchId;
    private String batchNo;
    private Integer subBatchSeq;
    private String idempotencyKey;
    /** 提交银行时的流水/请求号（供查询用） */
    private String requestNo;
    /** QUERYING 待查 / PAID 成功 / FAILED 失败 / DEAD 死信 */
    private String queryState;
    private Integer attempts;
    private LocalDateTime nextQueryAt;
    private String lastBankResp;
    private LocalDateTime finishTime;
}
