-- =====================================================================================
-- V1.6.115_20261117_optB_fund_plan_detail.sql
-- 目的：OPT-19 资金计划项目配置＋明细行——
--       ① md_fund_project 资金计划项目主数据（编码/名称/收付方向/状态）；
--       ② md_fund_project_map 公司×业务类型→项目映射；
--       ③ tr_fund_plan_line 资金计划明细行（计划总额=明细汇总，actual_amount 由付款执行归集）；
--       ④ tr_fund_plan_paid_log 付款批次→计划行 核销台账（批次重试去重）。
-- 性质：纯增量 DDL（CREATE TABLE IF NOT EXISTS，不动任何存量表/存量数据）。
--       两张 md_* 表刻意不建库级唯一键：带 del_flag 软删的 uk 只容一枚已删行，
--       「删除后重建同码」会撞 1062；唯一性走服务侧查重（MdFundProjectController）。
--       tr_fund_plan_line 无 del_flag：明细行整表重存（物理删＋插），软删会撞行号。
-- 执行方式：
--   mysql -h<host> -P3306 -uroot -p fssc < V1.6.115_20261117_optB_fund_plan_detail.sql
-- 回滚：V1.6.115_20261117_optB_fund_plan_detail_rollback.sql
-- =====================================================================================

CREATE TABLE IF NOT EXISTS md_fund_project (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL,
  project_code VARCHAR(50) NOT NULL COMMENT '项目编码（租户内唯一，服务侧查重）',
  project_name VARCHAR(100) NOT NULL COMMENT '项目名称',
  direction VARCHAR(10) NOT NULL DEFAULT 'OUT' COMMENT '收付方向 IN收/OUT付',
  status VARCHAR(20) NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL/DISABLED',
  remark VARCHAR(500) DEFAULT NULL,
  create_by BIGINT DEFAULT NULL,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_by BIGINT DEFAULT NULL,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  del_flag TINYINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  KEY idx_fund_project_code (tenant_id, project_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='资金计划项目（OPT-19）';

CREATE TABLE IF NOT EXISTS md_fund_project_map (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL,
  company_id BIGINT NOT NULL COMMENT '公司ID（sys_company.id）',
  company_name VARCHAR(200) DEFAULT NULL COMMENT '公司名称（冗余展示）',
  biz_type VARCHAR(30) NOT NULL COMMENT '业务类型 EXPENSE/PURCHASE/LOAN/REPAY/CONTRACT/OTHER',
  fund_project_id BIGINT NOT NULL COMMENT '资金计划项目ID（md_fund_project.id）',
  fund_project_name VARCHAR(100) DEFAULT NULL COMMENT '项目名称（冗余展示）',
  status VARCHAR(20) NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL/DISABLED',
  remark VARCHAR(500) DEFAULT NULL,
  create_by BIGINT DEFAULT NULL,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_by BIGINT DEFAULT NULL,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  del_flag TINYINT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  KEY idx_fund_project_map (tenant_id, company_id, biz_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='公司×业务类型→资金计划项目映射（OPT-19）';

CREATE TABLE IF NOT EXISTS tr_fund_plan_line (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT NOT NULL,
  plan_id BIGINT NOT NULL COMMENT '资金计划ID（tr_fund_plan.id）',
  line_no INT NOT NULL COMMENT '行号（保存时按顺序重编）',
  direction VARCHAR(10) NOT NULL COMMENT '收付方向 IN收/OUT付',
  counterparty_name VARCHAR(128) DEFAULT NULL COMMENT '往来单位名称（文本）',
  supplier_id BIGINT DEFAULT NULL COMMENT '往来单位档案ID（md_supplier.id，归集 id 优先/名称回退）',
  bank_account_text VARCHAR(128) DEFAULT NULL COMMENT '银行账户（文本，计划阶段账户可能未定）',
  amount DECIMAL(20,2) NOT NULL COMMENT '计划金额（对齐 tr_fund_plan 精度）',
  expect_date DATE DEFAULT NULL COMMENT '预计收付日期',
  fund_project_id BIGINT DEFAULT NULL COMMENT '资金计划项目ID（md_fund_project.id）',
  actual_amount DECIMAL(20,2) NOT NULL DEFAULT 0 COMMENT '已执行实际数（付款回写累加，编制入参强制清零）',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_fund_plan_line_plan (plan_id),
  KEY idx_fund_plan_line_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='资金计划明细行（OPT-19，整表重存无软删）';

CREATE TABLE IF NOT EXISTS tr_fund_plan_paid_log (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT DEFAULT NULL COMMENT '租户',
  plan_id BIGINT NOT NULL COMMENT '资金计划ID',
  line_id BIGINT NOT NULL COMMENT '资金计划明细行ID',
  batch_no VARCHAR(64) NOT NULL COMMENT '付款批次号',
  amount DECIMAL(20,2) NOT NULL COMMENT '本次归集金额（同批同行聚合后一条）',
  paid_at DATETIME DEFAULT NULL COMMENT '归集时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_batch_line (batch_no, line_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='付款批次→资金计划行 核销台账（OPT-19）';

-- ---------------------------------------------------------------------------
-- 执行后自检：四表存在、关键列/索引就位
-- ---------------------------------------------------------------------------
SELECT table_name, table_comment
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_name IN ('md_fund_project', 'md_fund_project_map', 'tr_fund_plan_line', 'tr_fund_plan_paid_log');

SELECT table_name, index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS cols, non_unique
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name IN ('md_fund_project', 'md_fund_project_map', 'tr_fund_plan_line', 'tr_fund_plan_paid_log')
GROUP BY table_name, index_name, non_unique;

SELECT COUNT(*) AS fund_project_rows FROM md_fund_project;
SELECT COUNT(*) AS fund_project_map_rows FROM md_fund_project_map;
SELECT COUNT(*) AS fund_plan_line_rows FROM tr_fund_plan_line;
SELECT COUNT(*) AS fund_plan_paid_log_rows FROM tr_fund_plan_paid_log;