-- =====================================================================================
-- V1.6.126_20261118_optC_ext_sync.sql
-- 目的：OPT-30 组织/人员外部同步通道（Q6 代判＝推送为主＋拉取备用，默认关闭）。
--   ① 新表 sys_ext_org_map（外部编码↔内部主键映射，幂等键＝租户+类型+外部编码）
--   ② 菜单：组织人员同步（/system/ext-sync，挂「系统配置」下）＋权限点
--      system:extsync:list / system:extsync:pull
--   ③ 通道开关与地址复用 ext_interface_config（category=EXT_SYNC）：
--      未配置或 status=DISABLED 时推送拒绝、定时拉取跳过 —— 默认关闭，按客户启用。
-- 性质：DDL 用 CREATE TABLE IF NOT EXISTS；种子 NOT EXISTS 防重，可重复执行。
-- 执行方式：
--   mysql -h<host> -uroot -p <db> < V1.6.126_20261118_optC_ext_sync.sql
-- 回滚：V1.6.126_20261118_optC_ext_sync_rollback.sql
-- =====================================================================================

CREATE TABLE IF NOT EXISTS sys_ext_org_map (
    id          bigint       NOT NULL AUTO_INCREMENT,
    tenant_id   bigint       NOT NULL COMMENT '租户ID【多租户隔离字段】',
    ext_type    varchar(10)  NOT NULL COMMENT 'ORG公司/DEPT部门/POST岗位/USER用户',
    ext_code    varchar(128) NOT NULL COMMENT '外部系统编码',
    ext_name    varchar(200) DEFAULT NULL COMMENT '外部名称（快照）',
    internal_id bigint       NOT NULL COMMENT '内部主键（按 ext_type 解释）',
    source      varchar(20)  DEFAULT 'SYNC' COMMENT 'API外部推送/PULL定时拉取',
    sync_time   datetime     DEFAULT NULL COMMENT '最后同步时间',
    status      varchar(20)  NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL/DISABLED外部已停用',
    create_by   bigint       DEFAULT NULL,
    create_time datetime     DEFAULT CURRENT_TIMESTAMP,
    update_by   bigint       DEFAULT NULL,
    update_time datetime     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    del_flag    tinyint      NOT NULL DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tenant_type_code (tenant_id, ext_type, ext_code),
    KEY idx_tenant_internal (tenant_id, ext_type, internal_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='外部组织/人员编码映射（OPT-30）';

-- ---------------------------------------------------------------------------
-- 菜单：组织人员同步（挂「系统配置」下，与「外部接口配置」相邻）
-- ---------------------------------------------------------------------------
INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '系统配置' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '组织人员同步', 'C', '/system/ext-sync', 'system/ExtSync', 'system:extsync:list',
       'Connection', 'SYS_ADVANCED', 'PC', 14, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM sys_menu WHERE path = '/system/ext-sync') z);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '系统配置' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '组织人员同步-查询', 'F', 'system:extsync:list', '#',
       'SYS_ADVANCED', 'PC', 9014, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM sys_menu WHERE perms = 'system:extsync:list' AND menu_type = 'F' AND del_flag = 0) z);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '系统配置' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '组织人员同步-拉取', 'F', 'system:extsync:pull', '#',
       'SYS_ADVANCED', 'PC', 9015, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM sys_menu WHERE perms = 'system:extsync:pull' AND menu_type = 'F' AND del_flag = 0) z);

-- 已持有「外部接口配置」权限的角色补授同步菜单与操作权限（同一管理岗职责）
INSERT INTO sys_role_menu (tenant_id, role_id, menu_id, create_by, create_time)
SELECT DISTINCT rm.tenant_id, rm.role_id, t.id, 1, NOW()
  FROM sys_role_menu rm
  JOIN sys_menu src
    ON src.id = rm.menu_id AND src.del_flag = 0 AND src.status = 1
   AND CONCAT(',', src.perms, ',') LIKE '%,system:extiface:list,%'
  JOIN sys_menu t
    ON t.del_flag = 0 AND t.status = 1
   AND (t.path = '/system/ext-sync' OR t.perms IN ('system:extsync:list', 'system:extsync:pull'))
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, role_id, menu_id FROM sys_role_menu) x
                    WHERE x.tenant_id = rm.tenant_id AND x.role_id = rm.role_id AND x.menu_id = t.id);
