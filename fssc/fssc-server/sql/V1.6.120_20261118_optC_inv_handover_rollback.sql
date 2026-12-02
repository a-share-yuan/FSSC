-- =====================================================================================
-- V1.6.120_20261118_optC_inv_handover_rollback.sql
-- 回滚 V1.6.120_20261118_optC_inv_handover.sql：
--   删交接单两表、inv_invoice.custodian_id 列、流程/路由/编号规则种子、菜单（软删）与角色授权。
-- 注意：custodian_id 删除会丢失已确认交接的经手人台账（remark 中【交接】留痕仍在）；
--       在途 INV_HANDOVER 流程实例不在本脚本处置范围，先清理在途单再回滚。
-- =====================================================================================

DROP TABLE IF EXISTS inv_handover_line;
DROP TABLE IF EXISTS inv_handover;

SET @sql := (
    SELECT IF(COUNT(*) > 0,
              'ALTER TABLE inv_invoice DROP COLUMN custodian_id',
              'SELECT ''skip: inv_invoice.custodian_id not exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'inv_invoice' AND column_name = 'custodian_id'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

DELETE FROM wf_business_flow WHERE biz_type = 'INV_HANDOVER' AND flow_code = 'INV_HANDOVER';
DELETE FROM wf_process_config WHERE biz_type = 'INV_HANDOVER' AND model_key = 'INV_HANDOVER';
DELETE FROM sys_number_rule WHERE rule_code = 'INV_HANDOVER';

DELETE rm FROM sys_role_menu rm
  JOIN sys_menu m ON m.id = rm.menu_id
 WHERE m.perms = 'inv:handover' AND m.del_flag = 0;

UPDATE sys_menu SET del_flag = 1 WHERE path IN ('/invoice/handover', '/invoice/handover-summary');
UPDATE sys_menu SET del_flag = 1 WHERE perms = 'inv:handover' AND menu_type = 'F' AND del_flag = 0;