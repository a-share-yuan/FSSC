package com.fssc.system.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fssc.common.entity.TenantAuditBase;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 外部组织/人员编码映射（sys_ext_org_map，带 tenant_id）。
 * 一行＝一个外部编码与内部主键的对应关系，是外部同步幂等的唯一键
 * （tenant_id + ext_type + ext_code）。重复推送同一编码只更新本行与目标记录，不新建第二条。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_ext_org_map")
public class SysExtOrgMap extends TenantAuditBase {

    /** 对象类型：ORG 公司 / DEPT 部门 / POST 岗位 / USER 用户 */
    private String extType;
    /** 外部系统编码（唯一键组成部分） */
    private String extCode;
    /** 外部名称（快照，便于对账时发现名称漂移） */
    private String extName;
    /** 内部主键（按 extType 解释：sys_company/sys_dept/sys_post/sys_user 的 id） */
    private Long internalId;
    /** 来源：API 外部推送 / PULL 定时拉取 */
    private String source;
    /** 最后一次同步时间 */
    private LocalDateTime syncTime;
    /** NORMAL正常 / DISABLED外部已停用 */
    private String status;
}
