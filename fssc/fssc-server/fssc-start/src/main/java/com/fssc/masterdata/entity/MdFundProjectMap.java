package com.fssc.masterdata.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 公司×业务类型→资金计划项目映射（md_fund_project_map）。
 * 名称列随外键冗余存储（与 md_item_cash_map 的 item_id+item_name 同形态），列表免联查。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("md_fund_project_map")
public class MdFundProjectMap extends TenantAuditBase {

    private static final long serialVersionUID = 1L;

    /** 公司ID（sys_company.id） */
    private Long companyId;

    /** 公司名称（冗余展示） */
    private String companyName;

    /** 业务类型：EXPENSE费用报销/PURCHASE采购付款/LOAN借款/REPAY还款/CONTRACT合同付款/OTHER其他 */
    private String bizType;

    /** 资金计划项目ID（md_fund_project.id） */
    private Long fundProjectId;

    /** 资金计划项目名称（冗余展示） */
    private String fundProjectName;

    /** NORMAL/DISABLED */
    private String status;

    private String remark;
}