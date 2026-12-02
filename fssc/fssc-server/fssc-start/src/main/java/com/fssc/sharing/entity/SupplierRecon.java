package com.fssc.sharing.entity;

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
 * 供应商对账单（supplier_recon）。
 * 应付管理与供应商对账的处理规则。
 * 状态流转：DRAFT 待确认（已生成、尚未发函） → SENT 对账函已发送 → CONFIRMED 双方确认 / DIFF 有差异 → RESOLVED 差异已处理。
 * 供应商确认：PENDING 待确认 → CONFIRMED 供应商确认一致 / REJECTED 供应商有异议。
 */
@Data
@TableName("supplier_recon")
public class SupplierRecon implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long supplierId;
    private String supplierName;
    private String reconNo;
    /** 对账期间 yyyyMM */
    private String period;

    /** 应付合计（期初余额 + 本期应付发生额，累计应付） */
    private BigDecimal payableAmount;
    /** 已付合计（累计已付） */
    private BigDecimal paidAmount;
    /** 余额（应付合计 - 已付合计，向后兼容） */
    private BigDecimal balance;

    /** 期初余额（截至上期的累计应付 - 累计已付） */
    private BigDecimal openingBalance;
    /** 本期应付发生额（本期发票价税合计） */
    private BigDecimal periodPayable;
    /** 本期已付发生额（本期付款金额） */
    private BigDecimal periodPaid;
    /** 期末余额（期初 + 本期应付 - 本期已付） */
    private BigDecimal closingBalance;

    /** 对账类型：AUTO 自动对账 / MANUAL 手工对账 */
    private String reconType;

    /** 对账函编号 */
    private String letterNo;
    /** 对账函状态：NONE 未发送 / SENT 已发送 / RECEIVED 已回函 */
    private String letterStatus;
    /** 对账函发出时间 */
    private LocalDateTime letterSentTime;
    /** 供应商回函时间 */
    private LocalDateTime letterReceivedTime;

    /** 供应商确认状态：PENDING 待确认 / CONFIRMED 确认一致 / REJECTED 有异议 */
    private String supplierConfirmStatus;
    /** 供应商确认时间 */
    private LocalDateTime supplierConfirmTime;
    /** 供应商确认备注 */
    private String supplierConfirmRemark;

    /** LinkU同步状态：NONE 未同步 / SYNCED 已同步 / FAILED 同步失败 */
    private String linkuSyncStatus;
    /** LinkU同步时间 */
    private LocalDateTime linkuSyncTime;
    /** LinkU侧对账单ID */
    private Long linkuReconId;
    /** LinkU侧供应商ID(partnerId) */
    private Long linkuPartnerId;

    // ==================== 商超统一结算单绑定与权威金额回传（V1.6.138） ====================

    /** 绑定商超统一结算单时间。 */
    private LocalDateTime linkuBindTime;
    /** 按商超申报的 AP 应付单号集合复算的权威应付额（FSSC 真值，不取商超上报值）。 */
    private BigDecimal linkuApAmount;
    /** 商超申报的 AR 费用额。FSSC 无 AR 费用模型，此值不做背书，仅参与 invoiceAmount 组合。 */
    private BigDecimal linkuArExpenseAmount;
    /** 回传状态：NONE 未绑定 / BOUND 已绑定待推送 / PUSHED 已成功 / FAILED 失败待重试。 */
    private String linkuPushStatus;
    /** 最近一次回传成功时间。 */
    private LocalDateTime linkuPushTime;
    /** 最近一次回传失败原因（不得包含密钥、token）。 */
    private String linkuPushError;
    /** 回传尝试次数（含重试）。 */
    private Integer linkuPushTryCount;

    public static final String LINKU_PUSH_NONE = "NONE";
    public static final String LINKU_PUSH_BOUND = "BOUND";
    public static final String LINKU_PUSH_PUSHED = "PUSHED";
    public static final String LINKU_PUSH_FAILED = "FAILED";

    /** DRAFT待确认（已生成未发函，词面统一）/SENT已发函/CONFIRMED双方确认/DIFF有差异/RESOLVED差异已处理 */
    private String status;
    private String diffRemark;
    private LocalDateTime confirmTime;
    private Long confirmBy;
    private String remark;
    /** 所属公司（多分子公司审批路由） */
    private Long companyId;
    // 同资金四表一样是裸字段：不标 fill 则 MP 的 INSERT/UPDATE 列清单不含该列，MetaObjectHandler 填值无效
    @TableField(fill = FieldFill.INSERT)
    private Long createBy;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updateBy;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
    private Integer delFlag;
}
