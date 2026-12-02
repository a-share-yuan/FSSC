-- ============================================================================
-- V1.6.138_20261201_linku_market_settlement_push_rollback.sql
-- 回滚 V1.6.138：移除商超统一结算单绑定与回传状态列、唯一索引。
--
-- 注意：回滚前必须确认 supplier_recon.linku_recon_id 无有效绑定（否则商超侧
--       bcp_recon_header.fssc_stmt_id 会指向一个不再有绑定关系的对账单）。
--       先执行下方校验，返回 0 行才可回滚。
-- ============================================================================

-- 校验：存在绑定则中止（返回非空即不可回滚）
SELECT id, recon_no, period, linku_recon_id, linku_push_status
  FROM supplier_recon
 WHERE linku_recon_id IS NOT NULL;

-- 以下 DDL 在确认上面返回 0 行后执行
ALTER TABLE supplier_recon DROP INDEX uk_supplier_recon_linku;

ALTER TABLE supplier_recon
    DROP COLUMN linku_push_try_count,
    DROP COLUMN linku_push_error,
    DROP COLUMN linku_push_time,
    DROP COLUMN linku_push_status,
    DROP COLUMN linku_ar_expense_amount,
    DROP COLUMN linku_ap_amount,
    DROP COLUMN linku_bind_time;
