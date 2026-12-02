-- =====================================================================================
-- V1.6.112_20261117_optB_loan_exception_rollback.sql
-- 回滚 V1.6.112_20261117_optB_loan_exception.sql：删除 exception_flag 列。
-- 注意：回滚后例外人员标记丢失（原例外账号恢复受额度拦截），执行前先导出备查。
-- =====================================================================================

SET @sql := (
    SELECT IF(COUNT(*) > 0,
        'ALTER TABLE md_loan_limit DROP COLUMN exception_flag',
        'SELECT ''skip: exception_flag not exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'md_loan_limit' AND column_name = 'exception_flag'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 自检：列应已不存在（0 行）
SELECT COUNT(*) AS exception_flag_remaining
FROM information_schema.columns
WHERE table_schema = DATABASE() AND table_name = 'md_loan_limit' AND column_name = 'exception_flag';