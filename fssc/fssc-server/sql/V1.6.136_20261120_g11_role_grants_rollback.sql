-- ============================================================================
-- V1.6.136 回滚：撤回 G11 实测补授的两项岗位权限
-- ============================================================================

SET NAMES utf8mb4;

DELETE rm FROM sys_role_menu rm
  JOIN sys_role r ON r.id = rm.role_id
 WHERE r.role_code = 'RECON_CLERK' AND rm.menu_id = 3216;

DELETE rm FROM sys_role_menu rm
  JOIN sys_role r ON r.id = rm.role_id
 WHERE r.role_code = 'SHARING_SUPPORT' AND rm.menu_id = 265;
