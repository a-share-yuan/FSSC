-- =====================================================================================
-- V1.6.112_20261117_optB_loan_exception.sql
-- 目的：借款例外人员——md_loan_limit 增 exception_flag 标记列。
-- 性质：纯增量 DDL（加 NOT NULL DEFAULT 0 列，存量行全部落 0＝正常受控，行为不变）。
--       exception_flag=1 的行在 ExpenseBillService.assertLoanLimit 放行并 log 留痕。
-- 执行方式：
--   mysql -h<host> -P3306 -uroot -p fssc < V1.6.112_20261117_optB_loan_exception.sql
-- 回滚：V1.6.112_20261117_optB_loan_exception_rollback.sql
-- =====================================================================================

SET @sql := (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE md_loan_limit ADD COLUMN exception_flag TINYINT NOT NULL DEFAULT 0 COMMENT ''例外人员标记 1=不受额度拦截（提交留痕放行） 0=正常受控''',
        'SELECT ''skip: exception_flag already exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'md_loan_limit' AND column_name = 'exception_flag'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------------
-- 执行后自检：列存在、默认 0、存量行无例外标记
-- ---------------------------------------------------------------------------
SELECT column_name, column_type, is_nullable, column_default
FROM information_schema.columns
WHERE table_schema = DATABASE() AND table_name = 'md_loan_limit' AND column_name = 'exception_flag';

SELECT exception_flag, COUNT(*) AS rows_cnt FROM md_loan_limit GROUP BY exception_flag;