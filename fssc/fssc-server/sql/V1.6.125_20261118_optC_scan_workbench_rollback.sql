-- =====================================================================================
-- V1.6.125_20261118_optC_scan_workbench_rollback.sql
-- 回滚 V1.6.125_20261118_optC_scan_workbench.sql：删扫描任务池、软删菜单与授权。
-- node_type 列保留（属节点配置的既有元数据面，删列会让实体与表再次不一致）。
-- 注意：已完成的扫描任务不影响流程（isScan 变量留在流程实例上，属引擎历史）。
-- =====================================================================================

DROP TABLE IF EXISTS wf_scan_task;

DELETE rm FROM sys_role_menu rm
  JOIN sys_menu m ON m.id = rm.menu_id
 WHERE m.path = '/image/scan-workbench' OR m.perms IN ('scan:list', 'scan:confirm');

UPDATE sys_menu SET del_flag = 1 WHERE path = '/image/scan-workbench';
UPDATE sys_menu SET del_flag = 1 WHERE perms IN ('scan:list', 'scan:confirm') AND menu_type = 'F';
