package com.fssc.customer.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 客户/往来单位（crm_customer，带 tenant_id，逻辑删除）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("crm_customer")
public class CrmCustomer extends TenantAuditBase {

    private String customerCode;
    @NotBlank(message = "客户名称(customerName)不能为空")
    @Size(max = 128, message = "客户名称最多 128 个字符")
    private String customerName;
    /**
     * 统一社会信用代码/纳税人识别号——档案的法定唯一标识（uk_cust_tenant_tax）。
     *
     * <p>选填但填了必须租户内唯一：名称会重名、会改名、会多空格全角，只有税号能唯一认人。
     * 开票/收款的购买方一律按此列匹配，不再按名称猜。</p>
     */
    @Size(max = 32, message = "税号最多 32 个字符")
    private String taxNo;
    /** 往来类型：CUSTOMER 客户 / SUPPLIER 供应商 / VENDOR 服务商 */
    @NotBlank(message = "往来类型(customerType)不能为空")
    private String customerType;
    private String contactName;
    /** 联系电话（选填，填了就必须合规：手机号或含区号固话） */
    @Pattern(regexp = "^(1[3-9]\\d{9}|0\\d{2,3}-?\\d{6,8}(-\\d{1,5})?)?$", message = "联系电话应为手机号或含区号固话（如 0731-88888888）")
    private String contactPhone;
    /** 邮箱（选填，填了就必须合规） */
    @Pattern(regexp = "^([A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})?$", message = "邮箱格式不正确")
    private String email;
    private String address;
    /** 信用等级 A/B/C */
    private String creditLevel;
    /** NORMAL/DISABLED */
    private String status;
    private String remark;
}
