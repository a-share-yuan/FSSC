package com.fssc.expense.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 费用分摊承担行（exp_cost_share_line，带 tenant_id）。
 * 一行＝一个目标承担组织；生效后按行生成该组织的报销草稿，claim_bill_id 回写生成的单据。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("exp_cost_share_line")
public class ExpCostShareLine extends TenantAuditBase {

    private Long shareId;
    /** 目标承担组织（sys_company.id） */
    private Long companyId;
    /** 目标承担部门（sys_dept.id），可空 */
    private Long deptId;
    /** 分摊比例(%)，RATIO 模式必填，合计=100 */
    private BigDecimal shareRatio;
    /** 分摊金额（RATIO 模式由比例×总额推导，末行吸收尾差） */
    private BigDecimal shareAmount;
    private String remark;
    /** 生效后生成的目标组织报销单（exp_bill.id） */
    private Long claimBillId;

    /** 列表展示用：目标组织名称（非表列） */
    @TableField(exist = false)
    private String companyName;
    /** 列表展示用：生成报销单号（非表列） */
    @TableField(exist = false)
    private String claimBillNo;
}