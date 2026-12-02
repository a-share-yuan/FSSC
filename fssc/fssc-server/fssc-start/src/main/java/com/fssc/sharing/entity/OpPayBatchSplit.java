package com.fssc.sharing.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 付款批次拆分关系（op_pay_batch_split，带 tenant_id）。
 * 一行＝母批与一个子批的拆分关系；子批是真实的 op_pay_batch 行（parent_batch_id + split_seq），
 * 各自走确认/审批/执行，各自生成出纳凭证（金额＝子批实付），母批只汇总状态。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("op_pay_batch_split")
public class OpPayBatchSplit extends TenantAuditBase {

    private Long parentBatchId;
    private String parentBatchNo;
    private Long subBatchId;
    private String subBatchNo;
    /** 子批金额（＝子批明细合计） */
    private BigDecimal amount;
    /** 子批明细条数 */
    private Integer detailCount;
    /** 子批当前状态快照（展示用，实时状态以 op_pay_batch 为准） */
    private String subStatus;
}
