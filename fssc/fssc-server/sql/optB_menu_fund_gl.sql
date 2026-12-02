-- =============================================================================
-- 批次B 菜单接线：OPT-19 资金计划项目配置 / OPT-20 凭证模板管理
-- =============================================================================
-- 只登记侧边栏入口与按钮权限载体（sys_menu / sys_role_menu），不改任何业务表：
--   ① OPT-19 新权限码 md:fundproject:* / md:fundprojectmap:*（各 list/create/update/delete）
--      以 8 条 F 行挂在「财税主数据」工作区（menu_name=财税主数据，现盘 id=3616，/cfg/finance）下，
--      与合同类型 F 行同形态（F 行承载按钮码，feature_code 随父 C 行 SYS_MASTER）。
--      页签可见性由 configWorkspaceRegistry 的 perm 门控消费 list 码。
--      授权对象＝CONFIG_ADMIN（数据配置管理员，现财税主数据维护角色）。
--   ② OPT-20「凭证模板」C 行挂在「共享运营」分组（menu_name=共享运营，现盘 id=105）下，
--      path=/sharing/voucher-template（静态路由已随代码注册），perms 沿用既有 sharing:config，
--      不新增权限点；feature_code 与父菜单同口径 FSSC_SHARED。
--      授权对象＝SHARING_SUPPORT（共享支持岗）＋FSSC_SUPERVISOR（共享主管）——现 sharing:config 持有角色。
--
-- 可重放：INSERT…SELECT…FROM DUAL WHERE NOT EXISTS（F 行按 perms 去重、C 行按 path 去重、
-- 授权按 role_id+menu_id 去重），重复执行不产生重复行。
-- 父级/角色 id 一律用 menu_name/role_code 子查询定位，不写死自增 id（环境间 id 可能不同）。
-- 回滚：见文末注释块（菜单软删＋授权物理删）。
-- =============================================================================

-- -----------------------------------------------------------------------------
-- ① OPT-19：资金计划项目 / 公司映射 按钮权限 F 行（parent=财税主数据）
-- -----------------------------------------------------------------------------
INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '财税主数据' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '资金计划项目-查询', 'F', NULL, NULL, 'md:fundproject:list', NULL,
       'SYS_MASTER', 'PC', 9110, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'md:fundproject:list' AND menu_type = 'F' AND del_flag = 0);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '财税主数据' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '资金计划项目-创建', 'F', NULL, NULL, 'md:fundproject:create', NULL,
       'SYS_MASTER', 'PC', 9120, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'md:fundproject:create' AND menu_type = 'F' AND del_flag = 0);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '财税主数据' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '资金计划项目-修改', 'F', NULL, NULL, 'md:fundproject:update', NULL,
       'SYS_MASTER', 'PC', 9130, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'md:fundproject:update' AND menu_type = 'F' AND del_flag = 0);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '财税主数据' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '资金计划项目-删除', 'F', NULL, NULL, 'md:fundproject:delete', NULL,
       'SYS_MASTER', 'PC', 9140, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'md:fundproject:delete' AND menu_type = 'F' AND del_flag = 0);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '财税主数据' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '公司资金项目映射-查询', 'F', NULL, NULL, 'md:fundprojectmap:list', NULL,
       'SYS_MASTER', 'PC', 9150, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'md:fundprojectmap:list' AND menu_type = 'F' AND del_flag = 0);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '财税主数据' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '公司资金项目映射-创建', 'F', NULL, NULL, 'md:fundprojectmap:create', NULL,
       'SYS_MASTER', 'PC', 9160, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'md:fundprojectmap:create' AND menu_type = 'F' AND del_flag = 0);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '财税主数据' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '公司资金项目映射-修改', 'F', NULL, NULL, 'md:fundprojectmap:update', NULL,
       'SYS_MASTER', 'PC', 9170, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'md:fundprojectmap:update' AND menu_type = 'F' AND del_flag = 0);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '财税主数据' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '公司资金项目映射-删除', 'F', NULL, NULL, 'md:fundprojectmap:delete', NULL,
       'SYS_MASTER', 'PC', 9180, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms = 'md:fundprojectmap:delete' AND menu_type = 'F' AND del_flag = 0);

-- F 行授权 CONFIG_ADMIN（现财税主数据维护角色；admin 走 *:*:* 通配无需授权）
INSERT INTO sys_role_menu (tenant_id, role_id, menu_id)
SELECT r.tenant_id, r.id, m.id
  FROM sys_role r
  JOIN sys_menu m ON m.menu_type = 'F' AND m.del_flag = 0
       AND m.perms IN ('md:fundproject:list', 'md:fundproject:create', 'md:fundproject:update', 'md:fundproject:delete',
                       'md:fundprojectmap:list', 'md:fundprojectmap:create', 'md:fundprojectmap:update', 'md:fundprojectmap:delete')
 WHERE r.role_code = 'CONFIG_ADMIN' AND r.del_flag = 0
   AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = r.id AND rm.menu_id = m.id);

-- -----------------------------------------------------------------------------
-- ② OPT-20：凭证模板 C 行（parent=共享运营；perms 沿用 sharing:config，不新增权限点）
-- -----------------------------------------------------------------------------
INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '共享运营' AND menu_type = 'M' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '凭证模板', 'C', '/sharing/voucher-template', 'sharing/voucher-template/index', 'sharing:config',
       'Document', 'FSSC_SHARED', 'PC', 7, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/sharing/voucher-template');

-- C 行授权 SHARING_SUPPORT＋FSSC_SUPERVISOR（现 sharing:config 持有角色）
INSERT INTO sys_role_menu (tenant_id, role_id, menu_id)
SELECT r.tenant_id, r.id, m.id
  FROM sys_role r
  JOIN sys_menu m ON m.path = '/sharing/voucher-template' AND m.del_flag = 0
 WHERE r.role_code IN ('SHARING_SUPPORT', 'FSSC_SUPERVISOR') AND r.del_flag = 0
   AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = r.id AND rm.menu_id = m.id);

-- -----------------------------------------------------------------------------
-- 执行后自检：8 条 F 行＋1 条 C 行就位；CONFIG_ADMIN 得 8 授权、两共享角色各得 1 授权
-- -----------------------------------------------------------------------------
SELECT perms, menu_name, parent_id, feature_code FROM sys_menu
 WHERE del_flag = 0 AND menu_type = 'F' AND perms LIKE 'md:fundproject%' ORDER BY sort;

SELECT id, parent_id, menu_name, path, perms, feature_code FROM sys_menu
 WHERE del_flag = 0 AND path = '/sharing/voucher-template';

SELECT r.role_code, COUNT(*) AS granted
  FROM sys_role_menu rm
  JOIN sys_role r ON r.id = rm.role_id
  JOIN sys_menu m ON m.id = rm.menu_id
 WHERE m.del_flag = 0
   AND ((m.menu_type = 'F' AND m.perms LIKE 'md:fundproject%') OR m.path = '/sharing/voucher-template')
 GROUP BY r.role_code;

-- -----------------------------------------------------------------------------
-- 回滚（按需手工执行；菜单软删不物理清除，授权物理删）：
-- UPDATE sys_menu SET del_flag = 1
--  WHERE menu_type = 'F' AND perms IN ('md:fundproject:list','md:fundproject:create','md:fundproject:update','md:fundproject:delete',
--                                      'md:fundprojectmap:list','md:fundprojectmap:create','md:fundprojectmap:update','md:fundprojectmap:delete');
-- UPDATE sys_menu SET del_flag = 1 WHERE path = '/sharing/voucher-template';
-- DELETE rm FROM sys_role_menu rm JOIN sys_menu m ON rm.menu_id = m.id
--  WHERE m.path = '/sharing/voucher-template'
--     OR (m.menu_type = 'F' AND m.perms LIKE 'md:fundproject%');
-- -----------------------------------------------------------------------------