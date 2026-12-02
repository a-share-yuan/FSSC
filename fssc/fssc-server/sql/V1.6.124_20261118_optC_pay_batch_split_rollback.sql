-- =====================================================================================
-- V1.6.124_20261118_optC_pay_batch_split_rollback.sql
-- 回滚 V1.6.124_20261118_optC_pay_batch_split.sql：删拆分关系表、移除 op_pay_batch 两列与索引。
-- 注意：已拆出的子批是独立批次行，不因回滚而合并回母批（资金事实须人工判定）。
-- 回滚前须确认无在途子批（否则母批容器语义丢失）。
-- =====================================================================================

DROP TABLE IF EXISTS op_pay_batch_split;

SET @sql := (
    SELECT IF(COUNT(*) > 0, 'ALTER TABLE op_pay_batch DROP INDEX idx_parent_batch',
        'SELECT ''skip: idx_parent_batch not exists'' AS note')
    FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'op_pay_batch' AND index_name = 'idx_parent_batch'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := (
    SELECT IF(COUNT(*) > 0, 'ALTER TABLE op_pay_batch DROP COLUMN split_seq',
        'SELECT ''skip: split_seq not exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'op_pay_batch' AND column_name = 'split_seq'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := (
    SELECT IF(COUNT(*) > 0, 'ALTER TABLE op_pay_batch DROP COLUMN parent_batch_id',
        'SELECT ''skip: parent_batch_id not exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'op_pay_batch' AND column_name = 'parent_batch_id'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
