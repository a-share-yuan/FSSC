-- =====================================================================================
-- V1.6.123_20261118_optC_inter_apply_rollback.sql
-- 回滚 V1.6.123_20261118_optC_inter_apply.sql：删申请表、流程/路由/编号种子、菜单（软删）与授权，
-- 并移除 gl_inter_offset.source_apply_id。
-- 注意：已由此生成的抵消对不因回滚而删除（记账事实须人工判定）。
-- =====================================================================================

DROP TABLE IF EXISTS gl_inter_apply;

DELETE FROM wf_business_flow WHERE biz_type = 'GL_INTER_APPLY' AND flow_code = 'GL_INTER_APPLY';
DELETE FROM wf_process_config WHERE biz_type = 'GL_INTER_APPLY' AND model_key = 'GL_INTER_APPLY';
DELETE FROM sys_number_rule WHERE rule_code = 'GL_INTER_APPLY';

DELETE rm FROM sys_role_menu rm
  JOIN sys_menu m ON m.id = rm.menu_id
 WHERE m.path = '/glex/inter-apply' OR m.perms IN ('gl:inter:apply', 'gl:inter:confirm');

UPDATE sys_menu SET del_flag = 1 WHERE path = '/glex/inter-apply';
UPDATE sys_menu SET del_flag = 1 WHERE perms IN ('gl:inter:apply', 'gl:inter:confirm') AND menu_type = 'F';

SET @sql := (
    SELECT IF(COUNT(*) > 0,
        'ALTER TABLE gl_inter_offset DROP COLUMN source_apply_id',
        'SELECT ''skip: gl_inter_offset.source_apply_id not exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'gl_inter_offset' AND column_name = 'source_apply_id'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
