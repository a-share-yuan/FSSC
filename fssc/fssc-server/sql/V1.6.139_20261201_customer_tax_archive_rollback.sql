-- V1.6.110 回滚
-- 注意：回滚会丢弃 inv_invoice.customer_id 与 crm_customer.tax_no 两列数据；
--       代码侧必须同步回退到「按名称回查/建户」的旧版 jar，否则开票会因缺列报错。

ALTER TABLE inv_invoice DROP INDEX idx_inv_tenant_customer;
ALTER TABLE inv_invoice DROP COLUMN customer_id;

ALTER TABLE crm_customer DROP INDEX idx_cust_tenant_name;
ALTER TABLE crm_customer DROP INDEX uk_cust_tenant_tax;
ALTER TABLE crm_customer DROP COLUMN tax_no;
