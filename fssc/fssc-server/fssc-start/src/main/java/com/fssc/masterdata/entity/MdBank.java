package com.fssc.masterdata.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 金融机构（银行主数据）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("md_bank")
public class MdBank extends TenantAuditBase {
    private static final long serialVersionUID = 1L;
    /** 银行编码 */
    private String bankCode;
    /** 银行名称 */
    private String bankName;
    /** 银行类型（国有/股份/外资等） */
    private String bankType;
    /** 联行号（12 位数字，选填；服务端入库前校验位数） */
    private String cnapsCode;
    /** 金融机构编码 */
    private String financeInstCode;
    /** 省份 */
    private String province;
    /** 城市 */
    private String city;
    /** 银行类别（如 国有商业银行/股份制商业银行/城商行/农商行 等） */
    private String bankCategory;
    /** 状态 */
    private String status;
    /** 备注 */
    private String remark;
}
