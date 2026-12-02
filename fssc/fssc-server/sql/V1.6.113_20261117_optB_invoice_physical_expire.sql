-- =====================================================================================
-- V1.6.113_20261117_optB_invoice_physical_expire.sql
-- 目的：实物发票台账＋到期管理。inv_invoice 增列：
--   medium      varchar(16) NOT NULL DEFAULT 'DIGITAL'  发票介质 PAPER(纸质)/DIGITAL(数电)
--   expire_date date NULL                               纸质票认证/抵扣到期日（可空）
-- 性质：纯 DDL（只加列＋一条到期扫描索引），可重复执行（已存在则跳过）。
-- 执行方式：
--   mysql -h<host> -uroot -p <db> < V1.6.113_20261117_optB_invoice_physical_expire.sql
-- 回滚：V1.6.113_20261117_optB_invoice_physical_expire_rollback.sql
-- =====================================================================================

-- ---------------------------------------------------------------------------
-- ① inv_invoice.medium
-- ---------------------------------------------------------------------------
SET @sql := (
    SELECT IF(
        COUNT(*) = 0,
        'ALTER TABLE inv_invoice ADD COLUMN medium varchar(16) NOT NULL DEFAULT ''DIGITAL'' COMMENT ''发票介质 PAPER|DIGITAL''',
        'SELECT ''skip: inv_invoice.medium already exists'' AS note'
    )
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'inv_invoice'
      AND column_name = 'medium'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------------
-- ② inv_invoice.expire_date
-- ---------------------------------------------------------------------------
SET @sql := (
    SELECT IF(
        COUNT(*) = 0,
        'ALTER TABLE inv_invoice ADD COLUMN expire_date date NULL COMMENT ''认证/抵扣到期日（纸质票）''',
        'SELECT ''skip: inv_invoice.expire_date already exists'' AS note'
    )
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'inv_invoice'
      AND column_name = 'expire_date'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------------
-- ③ 到期预警扫描索引（定时任务按 expire_date 上界扫描）
-- ---------------------------------------------------------------------------
SET @sql := (
    SELECT IF(
        COUNT(*) = 0,
        'ALTER TABLE inv_invoice ADD INDEX idx_expire_date (expire_date), ALGORITHM=INPLACE, LOCK=NONE',
        'SELECT ''skip: idx_expire_date already exists'' AS note'
    )
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'inv_invoice'
      AND index_name = 'idx_expire_date'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------------
-- 执行后自检：两列存在且默认值正确，索引存在
-- ---------------------------------------------------------------------------
SELECT column_name, column_type, is_nullable, column_default
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND table_name = 'inv_invoice'
  AND column_name IN ('medium', 'expire_date')
ORDER BY column_name;

SELECT index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS columns_in_order
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'inv_invoice'
  AND index_name = 'idx_expire_date'
GROUP BY index_name;