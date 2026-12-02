-- ============================================================================
-- V1.6.136（2026-11-20）：G11 实测发现的岗位权限缺口补授
-- ----------------------------------------------------------------------------
-- 1) RECON_CLERK（银企对账专员）缺 md:bankaccount:list：
--    「未达账项调节表」账户下拉为空、生成无数据（G5 缺陷 D-G5-07①）。
--    授予 menu 3216「银行账户查询」（perms=md:bankaccount:list,md:bank:list）。
-- 2) SHARING_SUPPORT（共享支持岗）缺 menu 265「系统设置（影像）」：
--    影像设置页只有按钮权限 3208/3635，无页面菜单入口，手册 G8.8 不可达
--    （G8 缺陷 D-G8-05）。补授页面菜单 265（perms=image:setting:list）。
-- 幂等：NOT EXISTS 判重，可重复执行。
-- ============================================================================

SET NAMES utf8mb4;

INSERT INTO sys_role_menu (tenant_id, role_id, menu_id)
SELECT r.tenant_id, r.id, 3216 FROM sys_role r
 WHERE r.role_code = 'RECON_CLERK'
   AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = r.id AND rm.menu_id = 3216);

INSERT INTO sys_role_menu (tenant_id, role_id, menu_id)
SELECT r.tenant_id, r.id, 265 FROM sys_role r
 WHERE r.role_code = 'SHARING_SUPPORT'
   AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = r.id AND rm.menu_id = 265);
