package com.fssc.masterdata.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 资金计划项目（md_fund_project）。
 * 与现金流量码（md_cash_flow）分工：现金流量码服务报表口径，
 * 资金计划项目服务资金计划明细行的收付归类（公司×业务类型映射见 md_fund_project_map）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("md_fund_project")
public class MdFundProject extends TenantAuditBase {

    private static final long serialVersionUID = 1L;

    /** 项目编码 */
    private String projectCode;

    /** 项目名称 */
    private String projectName;

    /** 收付方向 IN收/OUT付 */
    private String direction;

    /** NORMAL/DISABLED */
    private String status;

    private String remark;
}