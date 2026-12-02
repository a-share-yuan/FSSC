-- V1.6.139 客户档案成为唯一入口：补税号列 + 单据带客户ID
-- 背景：开票「购买方名称」是自由文本，后端按名称精确匹配、查不到就 INSERT 新客户，
--       导致同一客户多档案（应收按 customer_id 归集 ⇒ 账龄/信用/核销全部分叉）。
-- 关联缺陷：D-G3-18
-- 执行方式：手工执行并在迁移登记表登记（应用启动不自动跑本脚本）。

-- ① 客户档案补税号（唯一标识）。唯一索引允许多个 NULL，历史无税号的档案不会被卡住。
ALTER TABLE crm_customer
  ADD COLUMN tax_no VARCHAR(32) NULL COMMENT '统一社会信用代码/纳税人识别号（档案唯一标识）' AFTER customer_name,
  ADD UNIQUE KEY uk_cust_tenant_tax (tenant_id, tax_no),
  ADD KEY idx_cust_tenant_name (tenant_id, customer_name);

-- ② 发票带购买方客户档案ID。开票时选定，审批通过后据此生成应收，不再按名称回查。
ALTER TABLE inv_invoice
  ADD COLUMN customer_id BIGINT NULL COMMENT '购买方客户档案ID(crm_customer)，开票时选定' AFTER buyer_tax_no,
  ADD KEY idx_inv_tenant_customer (tenant_id, customer_id);

-- ③ 存量供应商影子档补税号（可选，先跑前查重；有重复税号时本段会失败，属预期，需人工合并后再跑）
--    只在「一行供应商对一行客户档案」且税号非空时回填。
-- UPDATE crm_customer c
--   JOIN md_supplier s
--     ON s.tenant_id = c.tenant_id
--    AND s.supplier_code = c.customer_code
--    AND s.del_flag = 0
--    AND s.tax_no IS NOT NULL AND TRIM(s.tax_no) <> ''
--    SET c.tax_no = TRIM(s.tax_no)
--  WHERE c.tax_no IS NULL
--    AND c.del_flag = 0;

-- ④ 执行后核对（应各返回 1 行）
-- SELECT COUNT(*) AS has_tax_col FROM information_schema.columns
--  WHERE table_schema = DATABASE() AND table_name = 'crm_customer' AND column_name = 'tax_no';
-- SELECT COUNT(*) AS has_cust_col FROM information_schema.columns
--  WHERE table_schema = DATABASE() AND table_name = 'inv_invoice' AND column_name = 'customer_id';
