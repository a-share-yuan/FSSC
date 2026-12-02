-- =============================================================================
-- 批次A 菜单接线：OPT-09 借款台账 / 账龄专页
-- =============================================================================
-- 只登记侧边栏入口（sys_menu），不改任何业务表与权限模型：
--   · 「借款台账」挂在「借款还款」分组（menu_name=借款还款，现盘 id=3054，父级=费用报账）下，
--     与兄弟页「借款/还款」(/expense/loan, sort=1) 同形态：C 子页 + 域权限码，本行 sort=2。
--   · 页面组件 views/expense/LoanLedger.vue，静态路由 expense/loan-ledger 已随代码注册；
--     菜单行是入口可见性的唯一开关（routePerms 同口径 exp:bill:list + F_LOAN）。
--
-- 权限码沿用既有端点：exp:bill:list（后端 ExpenseBillController.loanLedgerDetail @RequiresPerm），
-- 不新增权限点 ⇒ 已有借款菜单权限的角色无需重新授权即可见本页。
-- 特性码与父菜单同口径：FC_LOAN。图标 Money 取自现有菜单图标词表（与兄弟页 CreditCard 区分）。
--
-- 可重放：INSERT…SELECT…FROM DUAL WHERE NOT EXISTS 按 path 去重，重复执行不产生重复行。
-- 父级 id 用 menu_name 子查询定位，不写死自增 id（环境间 id 可能不同）。
-- 回滚：见文末注释块（按 path 软删）。
-- =============================================================================

INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '借款还款' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '借款台账', 'C', '/expense/loan-ledger', 'expense/loan-ledger/index', 'exp:bill:list',
       'Money', 'FC_LOAN', 'PC', 2, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE path = '/expense/loan-ledger');

-- -----------------------------------------------------------------------------
-- 回滚（按需手工执行，软删不物理清除）：
-- UPDATE sys_menu SET del_flag = 1 WHERE path = '/expense/loan-ledger';
-- -----------------------------------------------------------------------------