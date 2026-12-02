-- =====================================================================================
-- V1.6.121_20261118_optC_cost_share_rollback.sql
-- 回滚 V1.6.121_20261118_optC_cost_share.sql：
--   删分摊单两表、流程/路由/编号规则种子、菜单（软删）与角色授权。
-- 注意：已生效分摊单生成的目标组织报销草稿不在本脚本处置范围（业务单据须人工判定）；
--       已发起的 COST_SHARE 流程实例不在本脚本处置范围（引擎历史保留）。
-- =====================================================================================

DROP TABLE IF EXISTS exp_cost_share_line;
DROP TABLE IF EXISTS exp_cost_share;

DELETE FROM wf_business_flow WHERE biz_type = 'COST_SHARE' AND flow_code = 'COST_SHARE';
DELETE FROM wf_process_config WHERE biz_type = 'COST_SHARE' AND model_key = 'COST_SHARE';
DELETE FROM sys_number_rule WHERE rule_code = 'COST_SHARE';

DELETE rm FROM sys_role_menu rm
  JOIN sys_menu m ON m.id = rm.menu_id
 WHERE m.path = '/expense/cost-share';

UPDATE sys_menu SET del_flag = 1 WHERE path = '/expense/cost-share';
