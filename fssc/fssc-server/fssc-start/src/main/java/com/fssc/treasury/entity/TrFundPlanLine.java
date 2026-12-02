package com.fssc.treasury.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 资金计划明细行（tr_fund_plan_line）。
 * 无 del_flag：明细行整表重存（先物理删后插），软删会让重存撞行号唯一键。
 * actual_amount 由付款批次执行回写累加（PlanWritebackService.writeBackFundPlanOnBatchPaid），
 * 因此行编辑只放行 DRAFT/REJECTED 计划——进入执行后改行会抹掉已归集的实际数。
 */
@Data
@TableName("tr_fund_plan_line")
public class TrFundPlanLine implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField(fill = FieldFill.INSERT)
    private Long tenantId;

    private Long planId;
    /** 行号（保存时按顺序重编） */
    private Integer lineNo;
    /** 收付方向 IN收/OUT付 */
    private String direction;
    /** 往来单位名称（文本，历史口径） */
    private String counterpartyName;
    /** 往来单位档案ID（md_supplier.id，可空；回写归集 id 优先、名称回退，同 pay_plan 双路键） */
    private Long supplierId;
    /** 银行账户（文本，计划阶段账户可能未定） */
    private String bankAccountText;
    /** 计划金额 */
    private BigDecimal amount;
    /** 预计收付日期 */
    private LocalDate expectDate;
    /** 资金计划项目ID（md_fund_project.id） */
    private Long fundProjectId;
    /** 已执行实际数（付款回写累加） */
    private BigDecimal actualAmount;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}