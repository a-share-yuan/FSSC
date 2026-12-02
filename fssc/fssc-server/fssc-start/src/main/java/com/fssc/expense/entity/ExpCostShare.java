package com.fssc.expense.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 独立费用分摊单（exp_cost_share，带 tenant_id）。
 * 跨组织分摊收口为审批制：申请（比例合计=100% 或金额合计=总额）→ 审批 →
 * 生效收尾（{@code CostShareBizAction}）按承担行生成目标组织报销草稿（CLAIM DRAFT），
 * 与单据内分摊（exp_bill_share）同一落地形态——目标组织费用仍走报销链占用/核销预算，不另立分摊账。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("exp_cost_share")
public class ExpCostShare extends TenantAuditBase {

    /** 分摊单号（编号规则 COST_SHARE，缺规则时回落 FT+时间戳） */
    private String shareNo;
    /** 源费用单（exp_bill.id），可空＝无源单的独立分摊 */
    private Long sourceBillId;
    /** 源费用项（md_expense_item.id），可空；生成目标报销行时优先取源单首行费用项 */
    private Long sourceItemId;
    /** 源科目（md_subject.id），可空 */
    private Long sourceSubjectId;
    /** 分摊发起组织（数据权限口径） */
    private Long companyId;
    private Long deptId;
    /** 分摊总金额 */
    private BigDecimal totalAmount;
    /** 分摊事由 */
    private String reason;
    /** RATIO 按比例（合计=100%）/ AMOUNT 按金额（合计=总金额） */
    private String shareMode;
    /** DRAFT草稿 / APPROVING审批中 / EFFECTIVE已生效 / REJECTED已驳回 / VOID已作废 */
    private String status;
    /** Flowable 流程实例ID */
    private String procInstId;
    private Long applyUserId;
    private String applyUserName;
    private LocalDateTime applyTime;
    /** 审批通过并生成目标组织费用记录的时间 */
    private LocalDateTime effectTime;
    /** 驳回意见 */
    private String auditRemark;

    /** 详情/提交用：承担行（非表列） */
    @TableField(exist = false)
    private List<ExpCostShareLine> lines;
    /** 列表展示用：源单号（非表列） */
    @TableField(exist = false)
    private String sourceBillNo;
}