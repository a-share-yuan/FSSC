package com.fssc.invoice.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 发票交接单明细（inv_handover_line，带 tenant_id）：一票一行，份数默认 1 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("inv_handover_line")
public class InvHandoverLine extends TenantAuditBase {

    private Long handoverId;
    private Long invoiceId;
    /** 交接份数（同一发票多联次） */
    private Integer copies;
    private String remark;

    /** 展示用发票信息（非表列） */
    @TableField(exist = false)
    private String invoiceCode;
    @TableField(exist = false)
    private String invoiceNo;
    @TableField(exist = false)
    private String sellerName;
    @TableField(exist = false)
    private BigDecimal amount;
    @TableField(exist = false)
    private String medium;
}