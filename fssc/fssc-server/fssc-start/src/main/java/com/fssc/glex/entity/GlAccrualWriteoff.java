package com.fssc.glex.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 预提/待摊下推报销核销台账（gl_accrual_writeoff，带 tenant_id）。
 * 一行＝一次「下推翻销」：预提单 → 报销草稿，报销提交时按实际报销额释放对应预算占用。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("gl_accrual_writeoff")
public class GlAccrualWriteoff extends TenantAuditBase {

    /** 预提/待摊记账单（gl_journal_entry.id） */
    private Long accrualId;
    /** 预提单号（快照，便于台账展示不连表） */
    private String accrualNo;
    /** 下推生成的报销单（exp_bill.id） */
    private Long claimBillId;
    /** 报销单号（快照） */
    private String claimBillNo;
    /** 本次核销金额（下推时＝未核销余额；提交时按实际报销额回写） */
    private BigDecimal writeoffAmount;
    /** PENDING 已下推未提交 / RELEASED 已释放占用 / CANCELLED 报销单作废撤销下推 */
    private String status;

    /** 列表展示用：预提单类型（非表列） */
    @TableField(exist = false)
    private String entryType;
    /** 列表展示用：报销单当前状态（非表列） */
    @TableField(exist = false)
    private String claimStatus;
}
