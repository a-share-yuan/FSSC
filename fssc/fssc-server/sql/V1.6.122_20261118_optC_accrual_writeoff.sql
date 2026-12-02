-- =====================================================================================
-- V1.6.122_20261118_optC_accrual_writeoff.sql
-- 目的：OPT-26 预提→报销下推核销（Q2 代判＝下推核销，不做次期自动冲回）。
--   ① 新表 gl_accrual_writeoff（预提单→报销单的下推核销台账，带 tenant_id）
--   ② gl_journal_entry 增 write_off_status / write_off_amount（核销状态与累计核销额）
--   ③ 不新增菜单：入口挂在既有「总账专项 → 一般总账记账」页的预提/待摊行上
-- 口径：下推只登记台账，不动预算；报销提交时按实际报销额释放对应预提占用；
--       报销草稿作废时撤销登记。核销状态：UNWRITTEN 未核销 / PARTIAL 部分 / WRITTEN 已核销。
-- 性质：DDL guarded（已存在则跳过），可重复执行。
-- 执行方式：
--   mysql -h<host> -uroot -p <db> < V1.6.122_20261118_optC_accrual_writeoff.sql
-- 回滚：V1.6.122_20261118_optC_accrual_writeoff_rollback.sql
-- =====================================================================================

CREATE TABLE IF NOT EXISTS gl_accrual_writeoff (
    id               bigint        NOT NULL AUTO_INCREMENT,
    tenant_id        bigint        NOT NULL COMMENT '租户ID【多租户隔离字段】',
    accrual_id       bigint        NOT NULL COMMENT '预提/待摊记账单（gl_journal_entry.id）',
    accrual_no       varchar(32)   DEFAULT NULL COMMENT '预提单号（快照）',
    claim_bill_id    bigint        NOT NULL COMMENT '下推生成的报销单（exp_bill.id）',
    claim_bill_no    varchar(64)   DEFAULT NULL COMMENT '报销单号（快照）',
    writeoff_amount  decimal(20,2) NOT NULL COMMENT '核销金额（下推时=未核销余额；提交时按实际报销额回写）',
    status           varchar(20)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING已下推未提交/RELEASED已释放占用/CANCELLED撤销下推',
    create_by        bigint        DEFAULT NULL,
    create_time      datetime      DEFAULT CURRENT_TIMESTAMP,
    update_by        bigint        DEFAULT NULL,
    update_time      datetime      DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    del_flag         tinyint       NOT NULL DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tenant_claim (tenant_id, claim_bill_id),
    KEY idx_tenant_accrual (tenant_id, accrual_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='预提/待摊下推报销核销台账（OPT-26）';

-- gl_journal_entry.write_off_status
SET @sql := (
    SELECT IF(
        COUNT(*) = 0,
        'ALTER TABLE gl_journal_entry ADD COLUMN write_off_status varchar(20) NULL COMMENT ''核销状态：UNWRITTEN未核销/PARTIAL部分/WRITTEN已核销''',
        'SELECT ''skip: gl_journal_entry.write_off_status already exists'' AS note'
    )
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'gl_journal_entry'
      AND column_name = 'write_off_status'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- gl_journal_entry.write_off_amount
SET @sql := (
    SELECT IF(
        COUNT(*) = 0,
        'ALTER TABLE gl_journal_entry ADD COLUMN write_off_amount decimal(20,2) NULL DEFAULT 0.00 COMMENT ''累计已核销金额''',
        'SELECT ''skip: gl_journal_entry.write_off_amount already exists'' AS note'
    )
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'gl_journal_entry'
      AND column_name = 'write_off_amount'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
