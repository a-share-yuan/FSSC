-- =====================================================================================
-- V1.6.122_20261118_optC_accrual_writeoff_rollback.sql
-- 回滚 V1.6.122_20261118_optC_accrual_writeoff.sql：
--   删下推核销台账表；移除 gl_journal_entry 的两列。
-- 注意：已释放的预提预算占用不因回滚而恢复（流水在 bg_occupy，属既有账务事实）。
-- =====================================================================================

DROP TABLE IF EXISTS gl_accrual_writeoff;

SET @sql := (
    SELECT IF(COUNT(*) > 0,
        'ALTER TABLE gl_journal_entry DROP COLUMN write_off_amount',
        'SELECT ''skip: gl_journal_entry.write_off_amount not exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'gl_journal_entry' AND column_name = 'write_off_amount'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := (
    SELECT IF(COUNT(*) > 0,
        'ALTER TABLE gl_journal_entry DROP COLUMN write_off_status',
        'SELECT ''skip: gl_journal_entry.write_off_status not exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'gl_journal_entry' AND column_name = 'write_off_status'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
