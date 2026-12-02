-- =====================================================================================
-- V1.6.115_20261117_optB_fund_plan_detail_rollback.sql
-- 回滚 V1.6.115_20261117_optB_fund_plan_detail.sql：删除 OPT-19 四张新表。
-- 注意：回滚后资金计划项目/映射配置与明细行、归集台账全部丢失（存量计划表头金额不受影响），
--       执行前先导出备查。先删台账/明细行，再删映射/项目（引用方向）。
-- =====================================================================================

DROP TABLE IF EXISTS tr_fund_plan_paid_log;
DROP TABLE IF EXISTS tr_fund_plan_line;
DROP TABLE IF EXISTS md_fund_project_map;
DROP TABLE IF EXISTS md_fund_project;

-- 自检：四表应已不存在（0 行）
SELECT COUNT(*) AS opt19_tables_remaining
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_name IN ('md_fund_project', 'md_fund_project_map', 'tr_fund_plan_line', 'tr_fund_plan_paid_log');