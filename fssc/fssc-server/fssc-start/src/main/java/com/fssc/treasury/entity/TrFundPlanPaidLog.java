package com.fssc.treasury.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 付款批次→资金计划行 核销台账（tr_fund_plan_paid_log）。
 * 与 op_plan_paid_log 同形态：uk(batch_no, line_id) 保证批次重试/重执行不重复归集实际数。
 */
@Data
@TableName("tr_fund_plan_paid_log")
public class TrFundPlanPaidLog implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField(fill = FieldFill.INSERT)
    private Long tenantId;

    private Long planId;
    private Long lineId;
    private String batchNo;
    private BigDecimal amount;
    private LocalDateTime paidAt;
}