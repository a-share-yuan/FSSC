-- =============================================================================
-- 批次A 菜单接线：OPT-05 预算实际数导入 / OPT-08 对公待冲销报表
-- =============================================================================
-- 只登记侧边栏入口（sys_menu），不改任何业务表与权限模型：
--   · OPT-05「预算实际数导入」挂在「预算管理工作台」(path=/budget/workbench) 下，
--     成为其首个 C 子页。MenuTree 对「C 含 C 子级」渲染为折叠子菜单，并把工作台
--     自身列为「预算管理工作台总览」首项 —— 工作台入口不丢，导入页多一个侧栏直达。
--     页面同时是 budgetManage 工作区页签，无侧栏权限的账号仍可从工作台页签进。
--   · OPT-08「对公待冲销」挂在报表分组「应付与采购付款」(path=/reports/g-ap) 下，
--     与应付账龄/供应商付款/进项发票三张兄弟报表同形态（C 子页 + 域权限码）。
--     页签本身已并入 Reports.vue 的 g-ap 组，分组入口进去即可见；本行给侧栏直达。
--
-- 权限码沿用既有端点：导入＝budget:item:create（后端 BudgetController.actualImport）；
-- 待冲销＝report:view,report:p2p:view（后端 ReportQueryController @ReportDomain("P2P")）。
-- 特性码与父菜单同口径：预算＝F_BUDGET，应付报表＝FSSC_REPORT（仅共享版展开）。
--
-- 可重放：INSERT…SELECT…FROM DUAL WHERE NOT EXISTS 按 path 去重，重复执行不产生重复行。
-- 父级 id 用 menu_name+path 子查询定位，不写死自增 id（环境间 id 可能不同）。
-- 回滚：见文末注释块（按 path 软删）。
-- =============================================================================

-- -----------------------------------------------------------------------------
-- ① OPT-05 预算实际数导入（C 子页，挂预算管理工作台）
-- -----------------------------------------------------------------------------
INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM sys_menu WHERE menu_name = '预算管理工作台' AND path = '/budget/workbench' AND del_flag = 0 LIMIT 1),
       '预算实际数导入', 'C', '/budget/actual-import', 'budget/actual-import/index', 'budget:item:create',
       'Upload', 'F_BUDGET', 'PC', 1, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/budget/actual-import');

-- -----------------------------------------------------------------------------
-- ② OPT-08 对公待冲销（C 子页，挂应付与采购付款报表分组，排序接兄弟报表之后）
-- -----------------------------------------------------------------------------
INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM sys_menu WHERE menu_name = '应付与采购付款' AND path = '/reports/g-ap' AND del_flag = 0 LIMIT 1),
       '对公待冲销', 'C', '/reports/prepay-offset', 'reports/prepay-offset/index', 'report:view,report:p2p:view',
       'Money', 'FSSC_REPORT', 'PC', 4, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/reports/prepay-offset');

-- =============================================================================
-- 回滚（按需手动执行；软删保留痕迹，与全站 del_flag 口径一致）
-- =============================================================================
-- UPDATE sys_menu SET del_flag = 1 WHERE path IN ('/budget/actual-import', '/reports/prepay-offset');