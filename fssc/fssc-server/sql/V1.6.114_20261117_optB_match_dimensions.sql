-- =====================================================================================
-- V1.6.114_20261117_optB_match_dimensions.sql
-- 目的：发票批量自动匹配扩展两个容差维度（沿用 md_match_tolerance 维度机制，不另立配置表）：
--   INVOICE_TAX_CATEGORY     税务大类数容差（发票/单据明细行不同税率档数差，FIXED 档数）
--   INVOICE_SAME_RATE_AMOUNT 同税率金额容差（同税率档不含税金额差，PERCENT 百分比）
-- 性质：纯种子数据（通用兜底行 company/supplier 均 NULL），可重复执行。
--   种子值 0＝严格匹配（与三单匹配"无配置即 0"语义一致），上线后按需在
--   「三单匹配容差」页主表直接调整，无需改代码。
-- 租户范围：按 md_match_tolerance 已有租户逐户补种（当前仅租户 1），不触碰他表。
-- 执行方式：
--   mysql -h<host> -uroot -p <db> < V1.6.114_20261117_optB_match_dimensions.sql
-- 回滚：V1.6.114_20261117_optB_match_dimensions_rollback.sql
-- =====================================================================================

-- ---------------------------------------------------------------------------
-- ① INVOICE_TAX_CATEGORY 通用兜底（FIXED 0 档＝档数必须一致）
-- ---------------------------------------------------------------------------
INSERT INTO md_match_tolerance
    (tenant_id, dimension_code, company_id, supplier_id, tolerance_type, tolerance_value, remark, del_flag)
SELECT t.tenant_id, 'INVOICE_TAX_CATEGORY', NULL, NULL, 'FIXED', 0.0000,
       '发票自动匹配：税务大类数容差（税率档数差，0=档数须一致）', 0
FROM (SELECT DISTINCT tenant_id FROM md_match_tolerance) t
WHERE NOT EXISTS (
    SELECT 1 FROM md_match_tolerance x
    WHERE x.tenant_id = t.tenant_id
      AND x.dimension_code = 'INVOICE_TAX_CATEGORY'
      AND x.company_id IS NULL AND x.supplier_id IS NULL
);

-- ---------------------------------------------------------------------------
-- ② INVOICE_SAME_RATE_AMOUNT 通用兜底（PERCENT 0%＝同档金额必须一致）
-- ---------------------------------------------------------------------------
INSERT INTO md_match_tolerance
    (tenant_id, dimension_code, company_id, supplier_id, tolerance_type, tolerance_value, remark, del_flag)
SELECT t.tenant_id, 'INVOICE_SAME_RATE_AMOUNT', NULL, NULL, 'PERCENT', 0.0000,
       '发票自动匹配：同税率档不含税金额容差（百分比，0=金额须一致）', 0
FROM (SELECT DISTINCT tenant_id FROM md_match_tolerance) t
WHERE NOT EXISTS (
    SELECT 1 FROM md_match_tolerance x
    WHERE x.tenant_id = t.tenant_id
      AND x.dimension_code = 'INVOICE_SAME_RATE_AMOUNT'
      AND x.company_id IS NULL AND x.supplier_id IS NULL
);

-- ---------------------------------------------------------------------------
-- 执行后自检：两个新维度通用行应各就各位
-- ---------------------------------------------------------------------------
SELECT tenant_id, dimension_code, tolerance_type, tolerance_value, remark
FROM md_match_tolerance
WHERE dimension_code IN ('INVOICE_TAX_CATEGORY', 'INVOICE_SAME_RATE_AMOUNT')
  AND del_flag = 0
ORDER BY tenant_id, dimension_code;