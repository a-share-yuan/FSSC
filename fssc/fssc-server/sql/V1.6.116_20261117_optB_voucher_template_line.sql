-- =====================================================================================
-- V1.6.116_20261117_optB_voucher_template_line.sql
-- 目的：OPT-20 凭证模板多行映射——op_voucher_template_line 行定义子表
--       （template_id/line_no/direction D|C/subject_source/subject_value/
--         amount_source/amount_expr/aux_dept/aux_project/aux_supplier，带 tenant_id）。
-- 性质：纯增量 DDL（CREATE TABLE IF NOT EXISTS，不动存量表）。
--       刻意不做 INSERT…SELECT 存量派生：存量模板保持「无行定义→原单借贷科目对」兜底路径，
--       只有新配置行定义的模板才走按行生成（VoucherService.applyTemplateLines）。
--       行表无 del_flag：整表重存（物理删＋插），软删会撞 uk(template_id, line_no)。
--       字符集/排序规则对齐父表 op_voucher_template（utf8mb4_general_ci）。
-- 执行方式：
--   mysql -h<host> -P3306 -uroot -p fssc < V1.6.116_20261117_optB_voucher_template_line.sql
-- 回滚：V1.6.116_20261117_optB_voucher_template_line_rollback.sql
-- =====================================================================================

CREATE TABLE IF NOT EXISTS op_voucher_template_line (
  id BIGINT NOT NULL AUTO_INCREMENT,
  tenant_id BIGINT DEFAULT NULL COMMENT '租户',
  template_id BIGINT NOT NULL COMMENT '凭证模板ID（op_voucher_template.id）',
  line_no INT NOT NULL COMMENT '行号（保存时重编；凭证分录行号＝line_no×10）',
  direction VARCHAR(2) NOT NULL COMMENT '借贷方向 D借/C贷',
  subject_source VARCHAR(10) NOT NULL COMMENT '科目来源 FIXED固定编码/FIELD单据字段',
  subject_value VARCHAR(64) NOT NULL COMMENT 'FIXED→科目编码；FIELD→单据字符串字段名（title/billNo/payeeName）',
  amount_source VARCHAR(12) NOT NULL COMMENT '金额来源 FIXED_RATIO固定比例/FIELD单据金额字段',
  amount_expr VARCHAR(64) NOT NULL COMMENT 'FIXED_RATIO→比例数值（×单据总额）；FIELD→金额字段名（totalAmount/taxAmount等）',
  aux_dept TINYINT DEFAULT 0 COMMENT '辅助核算-部门 0否1是',
  aux_project TINYINT DEFAULT 0 COMMENT '辅助核算-项目 0否1是',
  aux_supplier TINYINT DEFAULT 0 COMMENT '辅助核算-供应商 0否1是',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_template_line (template_id, line_no),
  KEY idx_ovtl_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='凭证模板行定义（OPT-20 多行映射，整表重存无软删）';

-- ---------------------------------------------------------------------------
-- 执行后自检：表存在、唯一键就位、存量模板零派生（行数应为 0）
-- ---------------------------------------------------------------------------
SELECT table_name, table_comment
FROM information_schema.tables
WHERE table_schema = DATABASE() AND table_name = 'op_voucher_template_line';

SELECT index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS cols, non_unique
FROM information_schema.statistics
WHERE table_schema = DATABASE() AND table_name = 'op_voucher_template_line'
GROUP BY index_name, non_unique;

SELECT COUNT(*) AS template_line_rows FROM op_voucher_template_line;
SELECT COUNT(*) AS existing_templates FROM op_voucher_template WHERE del_flag = 0;