-- =====================================================================================
-- V1.6.126_20261118_optC_ext_sync_rollback.sql
-- 回滚 V1.6.126_20261118_optC_ext_sync.sql：删映射表、软删菜单与授权、删除 EXT_SYNC 通道配置。
-- 注意：已由同步建出的组织/用户不因回滚而删除（业务主数据须人工判定）。
-- =====================================================================================

DROP TABLE IF EXISTS sys_ext_org_map;

DELETE FROM ext_interface_config WHERE category = 'EXT_SYNC';

DELETE rm FROM sys_role_menu rm
  JOIN sys_menu m ON m.id = rm.menu_id
 WHERE m.path = '/system/ext-sync' OR m.perms IN ('system:extsync:list', 'system:extsync:pull');

UPDATE sys_menu SET del_flag = 1 WHERE path = '/system/ext-sync';
UPDATE sys_menu SET del_flag = 1 WHERE perms IN ('system:extsync:list', 'system:extsync:pull') AND menu_type = 'F';
