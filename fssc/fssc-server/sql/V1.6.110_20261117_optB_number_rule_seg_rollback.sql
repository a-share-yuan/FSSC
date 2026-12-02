-- =====================================================================================
-- V1.6.110_20261117_optB_number_rule_seg_rollback.sql
-- 回滚 V1.6.110_20261117_optB_number_rule_seg.sql：删除段定义子表。
-- 注意：回滚后已配置段定义的规则将回退单段（前缀+日期+流水）取号，编号形态会变；
--       仅在新引擎出问题时执行，执行前先导出 sys_number_rule_seg 备查。
-- =====================================================================================

DROP TABLE IF EXISTS sys_number_rule_seg;

-- 自检：表应已不存在（0 行）
SELECT COUNT(*) AS seg_table_remaining
FROM information_schema.tables
WHERE table_schema = DATABASE() AND table_name = 'sys_number_rule_seg';