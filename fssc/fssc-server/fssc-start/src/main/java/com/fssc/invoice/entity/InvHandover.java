package com.fssc.invoice.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 发票交接单（inv_handover，带 tenant_id）。
 * 制单→审批（INV_HANDOVER）→接收方确认→纸质票保管台账更新（经手人/保管备注）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("inv_handover")
public class InvHandover extends TenantAuditBase {

    /** 交接单号（编号规则 INV_HANDOVER，缺规则时回落 IH+时间戳） */
    private String handoverNo;
    /** 移交方（制单人） */
    private Long fromUserId;
    private Long fromDeptId;
    /** 接收方（确认接收的操作人） */
    private Long toUserId;
    private Long toDeptId;
    /** 制单日期（汇总按此归期间） */
    private LocalDate handoverDate;
    /** DRAFT草稿 / APPROVING审批中 / APPROVED待接收 / RECEIVED已接收 / REJECTED已驳回 */
    private String status;
    private String procInstId;
    /** 接收确认时间 */
    private LocalDateTime confirmTime;
    private String remark;
    /** 所属公司（数据权限） */
    private Long companyId;

    /** 列表展示用（非表列） */
    @TableField(exist = false)
    private String fromUserName;
    @TableField(exist = false)
    private String toUserName;
    @TableField(exist = false)
    private String fromDeptName;
    @TableField(exist = false)
    private String toDeptName;
    @TableField(exist = false)
    private Integer lineCount;
    /** 份数合计（Σ明细 copies） */
    @TableField(exist = false)
    private Integer copies;
}