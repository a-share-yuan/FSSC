package com.fssc.invoice.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 发票变更申请单（inv_change_request，带 tenant_id）。
 * 进项补录票金额更正收口为审批制：申请时快照原值，审批通过后由收尾动作调
 * {@code InvoiceService.applyCorrectEntry} 生效，未审批不改值。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("inv_change_request")
public class InvChangeRequest extends TenantAuditBase {

    /** 变更单号（编号规则 INV_CHANGE，缺规则时回落 IC+时间戳） */
    private String changeNo;
    private Long invoiceId;
    /** 申请时点原值快照（不含税/税额/价税合计） */
    private BigDecimal origNetAmount;
    private BigDecimal origTaxAmount;
    private BigDecimal origAmount;
    /** 申请新值 */
    private BigDecimal newNetAmount;
    private BigDecimal newTaxAmount;
    private BigDecimal newAmount;
    /** 变更事由 */
    private String reason;
    /** DRAFT草稿 / APPROVING审批中 / APPROVED已生效 / REJECTED已驳回 */
    private String status;
    /** Flowable 流程实例ID */
    private String procInstId;
    private Long applyUserId;
    private LocalDateTime applyTime;
    /** 审批通过并改值生效的时间 */
    private LocalDateTime effectTime;
    /** 所属公司（数据权限，与发票同口径） */
    private Long companyId;

    /** 列表展示用：发票号码/销方（非表列） */
    @TableField(exist = false)
    private String invoiceNo;
    @TableField(exist = false)
    private String sellerName;
}