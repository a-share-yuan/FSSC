-- =====================================================================================
-- V1.6.114_20261117_optB_match_dimensions_rollback.sql
-- 回滚：软删本次种子的两个自动匹配容差维度通用行（不动公司/供应商级个性化行）。
-- 可重复执行。注意：唯一键 uk_match_tol_dim_scope 不含 del_flag，
-- 回滚后如需重新执行正向脚本，须先物理删除这两条软删行（否则 NOT EXISTS 判存在而跳过）。
-- =====================================================================================

UPDATE md_match_tolerance
SET del_flag = 1
WHERE dimension_code IN ('INVOICE_TAX_CATEGORY', 'INVOICE_SAME_RATE_AMOUNT')
  AND company_id IS NULL AND supplier_id IS NULL
  AND del_flag = 0;

-- 自检：应返回 0 行
SELECT id, tenant_id, dimension_code
FROM md_match_tolerance
WHERE dimension_code IN ('INVOICE_TAX_CATEGORY', 'INVOICE_SAME_RATE_AMOUNT')
  AND company_id IS NULL AND supplier_id IS NULL
  AND del_flag = 0;