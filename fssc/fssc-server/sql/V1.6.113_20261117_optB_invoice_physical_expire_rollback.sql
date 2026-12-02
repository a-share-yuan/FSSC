-- =====================================================================================
-- V1.6.113_20261117_optB_invoice_physical_expire_rollback.sql
-- 回滚：删除 inv_invoice 的 medium / expire_date 列与到期扫描索引。
-- 注意：会丢失已登记的介质与到期日数据，回滚前先确认。可重复执行。
-- =====================================================================================

SET @sql := (
    SELECT IF(
        COUNT(*) > 0,
        'ALTER TABLE inv_invoice DROP INDEX idx_expire_date, ALGORITHM=INPLACE, LOCK=NONE',
        'SELECT ''skip: idx_expire_date not exists'' AS note'
    )
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'inv_invoice'
      AND index_name = 'idx_expire_date'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := (
    SELECT IF(
        COUNT(*) > 0,
        'ALTER TABLE inv_invoice DROP COLUMN expire_date',
        'SELECT ''skip: inv_invoice.expire_date not exists'' AS note'
    )
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'inv_invoice'
      AND column_name = 'expire_date'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := (
    SELECT IF(
        COUNT(*) > 0,
        'ALTER TABLE inv_invoice DROP COLUMN medium',
        'SELECT ''skip: inv_invoice.medium not exists'' AS note'
    )
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'inv_invoice'
      AND column_name = 'medium'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 自检：应返回 0 行
SELECT column_name
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND table_name = 'inv_invoice'
  AND column_name IN ('medium', 'expire_date');