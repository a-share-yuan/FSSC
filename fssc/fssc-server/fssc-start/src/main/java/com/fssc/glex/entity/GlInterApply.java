package com.fssc.glex.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 内部往来申请（gl_inter_apply，带 tenant_id）。
 *
 * <p>发起方登记「我应收对方多少」，走内部审批后转「待对方确认」；对方确认后该笔才成为
 * 期末内部往来抵消的来源。<b>未确认的申请不参与抵消</b>——这是本单证存在的意义：
 * 抵消金额不再是系统按余额猜出来的，而是双方都认过的对。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("gl_inter_apply")
public class GlInterApply extends TenantAuditBase {

    /** 申请单号 */
    private String applyNo;
    /** 会计期间 yyyyMM（期末抵消按此归集） */
    private String period;
    /** 发起方（挂账方，应收方向）sys_company.id */
    private Long fromCompanyId;
    /** 对方（应付方向）sys_company.id */
    private Long toCompanyId;
    /** 往来金额 */
    private BigDecimal amount;
    /** 挂账事由 */
    private String reason;
    /**
     * DRAFT草稿 / APPROVING内部审批中 / CONFIRMING待对方确认 / CONFIRMED双方已确认 /
     * REJECTED已驳回 / VOID已作废
     */
    private String status;
    /** Flowable 流程实例ID */
    private String procInstId;
    private Long applyUserId;
    private String applyUserName;
    private LocalDateTime applyTime;
    /** 对方确认人/时间/意见 */
    private Long confirmUserId;
    private String confirmUserName;
    private LocalDateTime confirmTime;
    private String confirmRemark;
    /** 期末抵消生成后回写往来应付侧记录（gl_inter_offset.id） */
    private Long offsetId;
    /** 驳回意见 */
    private String auditRemark;

    /** 列表展示用：发起方名称（非表列） */
    @TableField(exist = false)
    private String fromCompanyName;
    /** 列表展示用：对方名称（非表列） */
    @TableField(exist = false)
    private String toCompanyName;
}
