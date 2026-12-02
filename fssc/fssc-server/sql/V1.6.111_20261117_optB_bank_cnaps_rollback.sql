-- =====================================================================================
-- V1.6.111_20261117_optB_bank_cnaps_rollback.sql
-- 回滚 V1.6.111_20261117_optB_bank_cnaps.sql：删除 md_bank 五个增强列。
-- 注意：列内已录入的联行号/机构编码/区域数据随删列丢失，执行前先导出备查。
-- =====================================================================================

SET @sql := (
    SELECT IF(COUNT(*) > 0,
        'ALTER TABLE md_bank DROP COLUMN cnaps_code',
        'SELECT ''skip: cnaps_code not exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'md_bank' AND column_name = 'cnaps_code'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := (
    SELECT IF(COUNT(*) > 0,
        'ALTER TABLE md_bank DROP COLUMN finance_inst_code',
        'SELECT ''skip: finance_inst_code not exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'md_bank' AND column_name = 'finance_inst_code'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := (
    SELECT IF(COUNT(*) > 0,
        'ALTER TABLE md_bank DROP COLUMN province',
        'SELECT ''skip: province not exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'md_bank' AND column_name = 'province'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := (
    SELECT IF(COUNT(*) > 0,
        'ALTER TABLE md_bank DROP COLUMN city',
        'SELECT ''skip: city not exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'md_bank' AND column_name = 'city'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := (
    SELECT IF(COUNT(*) > 0,
        'ALTER TABLE md_bank DROP COLUMN bank_category',
        'SELECT ''skip: bank_category not exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'md_bank' AND column_name = 'bank_category'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 自检：五列应均已不存在（0 行）
SELECT COUNT(*) AS enh_columns_remaining
FROM information_schema.columns
WHERE table_schema = DATABASE() AND table_name = 'md_bank'
  AND column_name IN ('cnaps_code', 'finance_inst_code', 'province', 'city', 'bank_category');