package com.fssc.glex.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 一般总账记账（gl_journal_entry，带 tenant_id）。四类：ACCRUAL 费用预提/DEFER 费用待摊/MANUAL 手工凭证/OTHER_RECEIPT 其他收款。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("gl_journal_entry")
public class GlJournalEntry extends TenantAuditBase {

    /** 记账公司（组织合法性守卫） */
    private Long companyId;
    /** 记账单号 */
    private String entryNo;
    /** ACCRUAL/DEFER/MANUAL/OTHER_RECEIPT */
    private String entryType;
    /** 会计期间 yyyyMM */
    private String period;
    /** 凭证摘要 */
    private String summary;
    /** 借方科目 md_subject.id */
    private Long debitSubjectId;
    /** 贷方科目 md_subject.id */
    private Long creditSubjectId;
    /** 金额 */
    private BigDecimal amount;
    /** DRAFT/POSTED */
    private String status;
    /** 记账凭证号 */
    private String voucherNo;

    // ── 预算「申请占用」维度（仅 ACCRUAL/DEFER 用；口径见 GlJournalService#generate） ──

    /** 费用项目（md_expense_item.id）：预提/待摊的预算维度来源 */
    private Long expenseItemId;
    /** 承担部门（sys_dept.id）：预算维度来源，可空（公司级预算行不区分部门） */
    private Long deptId;
    /** 实际占用到的预算明细（bg_item.id）；空＝未命中预算行（未占用，见 budgetOccupyStatus） */
    private Long budgetItemId;
    /** 预算占用状态：OCCUPIED 已申请占用 / RELEASED 已冲回 / NONE 未匹配预算行未占用 / null 本类型不涉预算 */
    private String budgetOccupyStatus;

    // ── 预提/待摊「下推报销核销」维度（仅 ACCRUAL/DEFER 用） ──

    /** 核销状态：UNWRITTEN 未核销 / PARTIAL 部分核销 / WRITTEN 已核销 / null 本类型不涉核销 */
    private String writeOffStatus;
    /** 已核销金额（下推报销提交时按实际报销额累计） */
    private java.math.BigDecimal writeOffAmount;
}