-- V1.6.128 回滚
DELETE FROM ext_interface_config WHERE interface_code IN ('NC_ERP','OA_GROUP') AND tenant_id=1;
DROP TABLE IF EXISTS op_bank_async_request;
