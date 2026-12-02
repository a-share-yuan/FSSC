-- =====================================================================================
-- V1.6.116_20261117_optB_voucher_template_line_rollback.sql
-- 回滚 V1.6.116_20261117_optB_voucher_template_line.sql：删除行定义子表。
-- 注意：回滚后已配置的多行映射丢失，相关模板回到「单借贷科目对」兜底路径（存量行为），
--       执行前先导出 op_voucher_template_line 备查。
-- =====================================================================================

DROP TABLE IF EXISTS op_voucher_template_line;

-- 自检：表应已不存在（0 行）
SELECT COUNT(*) AS template_line_table_remaining
FROM information_schema.tables
WHERE table_schema = DATABASE() AND table_name = 'op_voucher_template_line';