-- =====================================================================================
-- V1.6.119_20261118_optC_inv_change_rollback.sql
-- 回滚 V1.6.119_20261118_optC_inv_change.sql：
--   删变更单表、流程/路由/编号规则种子、菜单（软删）与角色授权。
-- 注意：已发起的 INV_CHANGE 流程实例不在本脚本处置范围（引擎历史保留）；
--       回滚后应用重启不再部署该 key，在途单将无法继续审批——先清理在途单再回滚。
-- =====================================================================================

DROP TABLE IF EXISTS inv_change_request;

DELETE FROM wf_business_flow WHERE biz_type = 'INV_CHANGE' AND flow_code = 'INV_CHANGE';
DELETE FROM wf_process_config WHERE biz_type = 'INV_CHANGE' AND model_key = 'INV_CHANGE';
DELETE FROM sys_number_rule WHERE rule_code = 'INV_CHANGE';

DELETE rm FROM sys_role_menu rm
  JOIN sys_menu m ON m.id = rm.menu_id
 WHERE m.perms = 'inv:change' AND m.del_flag = 0;

UPDATE sys_menu SET del_flag = 1 WHERE path = '/invoice/change';
UPDATE sys_menu SET del_flag = 1 WHERE perms = 'inv:change' AND menu_type = 'F' AND del_flag = 0;