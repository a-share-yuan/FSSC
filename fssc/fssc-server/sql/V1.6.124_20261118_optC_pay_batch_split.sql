-- =====================================================================================
-- V1.6.124_20261118_optC_pay_batch_split.sql
-- 目的：OPT-28 付款批次拆分（Q1 代判＝子批各出凭证、母批只汇总状态）。
--   ① op_pay_batch 增 parent_batch_id / split_seq（子批是真实批次行）
--   ② 新表 op_pay_batch_split（母批↔子批拆分关系与金额/条数快照）
--   ③ 不新增菜单：拆分入口在既有「付款批次」页；父批次状态 SPLIT 只汇总状态、不出证
--
-- [注意]  代码落地≠生产启用：涉资金凭证口径，启用须单独人工放行窗（方案册 §五第 3 条）。
-- 性质：DDL guarded；可重复执行。
-- 执行方式：
--   mysql -h<host> -uroot -p <db> < V1.6.124_20261118_optC_pay_batch_split.sql
-- 回滚：V1.6.124_20261118_optC_pay_batch_split_rollback.sql
-- =====================================================================================

SET @sql := (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE op_pay_batch ADD COLUMN parent_batch_id bigint NULL COMMENT ''父批次ID（拆分子批指向母批）''',
        'SELECT ''skip: op_pay_batch.parent_batch_id already exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'op_pay_batch' AND column_name = 'parent_batch_id'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE op_pay_batch ADD COLUMN split_seq int NULL COMMENT ''子批序号（母批内 1..N）''',
        'SELECT ''skip: op_pay_batch.split_seq already exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'op_pay_batch' AND column_name = 'split_seq'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql := (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE op_pay_batch ADD KEY idx_parent_batch (parent_batch_id)',
        'SELECT ''skip: op_pay_batch.idx_parent_batch already exists'' AS note')
    FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'op_pay_batch' AND index_name = 'idx_parent_batch'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS op_pay_batch_split (
    id              bigint        NOT NULL AUTO_INCREMENT,
    tenant_id       bigint        NOT NULL COMMENT '租户ID【多租户隔离字段】',
    parent_batch_id bigint        NOT NULL COMMENT '母批（op_pay_batch.id）',
    parent_batch_no varchar(64)   DEFAULT NULL COMMENT '母批号（快照）',
    sub_batch_id    bigint        NOT NULL COMMENT '子批（op_pay_batch.id）',
    sub_batch_no    varchar(64)   DEFAULT NULL COMMENT '子批号（快照）',
    amount          decimal(20,2) NOT NULL COMMENT '子批金额（＝子批明细合计）',
    detail_count    int           NOT NULL DEFAULT 0 COMMENT '子批明细条数',
    sub_status      varchar(20)   DEFAULT NULL COMMENT '子批状态快照（实时状态以 op_pay_batch 为准）',
    create_by       bigint        DEFAULT NULL,
    create_time     datetime      DEFAULT CURRENT_TIMESTAMP,
    update_by       bigint        DEFAULT NULL,
    update_time     datetime      DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    del_flag        tinyint       NOT NULL DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tenant_sub (tenant_id, sub_batch_id),
    KEY idx_tenant_parent (tenant_id, parent_batch_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='付款批次拆分关系（OPT-28）';
