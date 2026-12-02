-- =====================================================================================
-- V1.6.111_20261117_optB_bank_cnaps.sql
-- 目的：银行主数据增强——md_bank 增 联行号/金融机构编码/省/市/类别 五列。
-- 性质：纯增量 DDL（只加可空列，不改存量列语义），可重复执行（已存在则跳过）。
--       联行号 12 位数字校验在前后端录入侧（MasterConfigController.normalizeCnaps），
--       列本身可空＝存量行不受影响；收款账户选银行处经 /bank/options 带出联行号。
-- 执行方式：
--   mysql -h<host> -P3306 -uroot -p fssc < V1.6.111_20261117_optB_bank_cnaps.sql
-- 回滚：V1.6.111_20261117_optB_bank_cnaps_rollback.sql
-- =====================================================================================

-- ① cnaps_code 联行号
SET @sql := (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE md_bank ADD COLUMN cnaps_code VARCHAR(12) NULL COMMENT ''联行号（12位数字，选填）''',
        'SELECT ''skip: cnaps_code already exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'md_bank' AND column_name = 'cnaps_code'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ② finance_inst_code 金融机构编码
SET @sql := (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE md_bank ADD COLUMN finance_inst_code VARCHAR(64) NULL COMMENT ''金融机构编码''',
        'SELECT ''skip: finance_inst_code already exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'md_bank' AND column_name = 'finance_inst_code'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ③ province 省份
SET @sql := (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE md_bank ADD COLUMN province VARCHAR(50) NULL COMMENT ''省份''',
        'SELECT ''skip: province already exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'md_bank' AND column_name = 'province'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ④ city 城市
SET @sql := (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE md_bank ADD COLUMN city VARCHAR(50) NULL COMMENT ''城市''',
        'SELECT ''skip: city already exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'md_bank' AND column_name = 'city'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ⑤ bank_category 银行类别
SET @sql := (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE md_bank ADD COLUMN bank_category VARCHAR(32) NULL COMMENT ''银行类别（国有商业银行/股份制商业银行/城商行/农商行等）''',
        'SELECT ''skip: bank_category already exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'md_bank' AND column_name = 'bank_category'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------------
-- 执行后自检：五列都应存在且可空
-- ---------------------------------------------------------------------------
SELECT column_name, column_type, is_nullable
FROM information_schema.columns
WHERE table_schema = DATABASE() AND table_name = 'md_bank'
  AND column_name IN ('cnaps_code', 'finance_inst_code', 'province', 'city', 'bank_category')
ORDER BY ordinal_position;