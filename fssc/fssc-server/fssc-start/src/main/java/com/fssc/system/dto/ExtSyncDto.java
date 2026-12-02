package com.fssc.system.dto;

import lombok.Data;

/** 外部组织/人员同步入参（推送体与拉取体的同一形态）。 */
@Data
public class ExtSyncDto {

    /** ORG 公司 / DEPT 部门 / POST 岗位 / USER 用户 */
    private String type;
    /** 外部唯一编码（ORA_ORG_001 / ORA_USER_0001 …） */
    private String code;
    /** 名称（公司名/部门名/岗位名/姓名） */
    private String name;
    /** 上级编码（ORG 的上级公司、DEPT 的上级部门） */
    private String parentCode;
    /** 所属公司编码（DEPT/POST/USER 用） */
    private String companyCode;
    /** 所属部门编码（POST/USER 用） */
    private String deptCode;
    /** 所属岗位编码（USER 用） */
    private String postCode;
    /** 登录账号（USER 用；缺省取 code） */
    private String loginName;
    /** 手机号 */
    private String mobile;
    /** 邮箱 */
    private String email;
    /** 员工工号 */
    private String empNo;
    /** NORMAL / DISABLED（缺省 NORMAL） */
    private String status;
}
