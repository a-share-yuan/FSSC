-- ============================================================================
-- V1.6.138_20261201_linku_market_settlement_push.sql
--
-- 目的：让 FSSC 能承接「商超版统一结算单」的绑定，并记录权威金额回传状态。
--
-- 背景：
--   1. supplier_recon 早有 linku_recon_id 列，但唯一写入方 syncToLinkU() 已标 @Deprecated
--      且用 System.currentTimeMillis() 造假值，该列实际从未被真实写入；
--   2. 商超版（LinkU-market）确认统一结算单后，需把「本单 AP 应付单号集合 + AR 费用额」
--      报给 FSSC 绑定；FSSC 按单号复算 AP 权威额后，再经反向通道回传。
--   3. 回传失败必须可重试、可审计，且不得改动权威金额本身。
--
-- 做法：
--   ① linku_recon_id 加唯一索引：一张 FSSC 对账单只能绑定一张商超结算单；
--   ② 新增绑定与推送状态列；
--   ③ 不新增映射表：供应商编码翻译由调用方（LinkU 的 PartnerCodeResolver）在出口完成，
--      FSSC 只认自己的 vendor_code，用「单据集合必须属于该 vendor + company」做硬校验。
--
-- 幂等：全部 DDL 带 information_schema 守卫，可重复执行。
-- 回滚：见同名 _rollback.sql（只删列与索引，不动业务数据）。
-- ============================================================================

SET NAMES utf8mb4;

DELIMITER $$

DROP PROCEDURE IF EXISTS fs_v16138_linku_market_push$$
CREATE PROCEDURE fs_v16138_linku_market_push()
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'supplier_recon'
                     AND COLUMN_NAME = 'linku_bind_time') THEN
        ALTER TABLE supplier_recon
            ADD COLUMN linku_bind_time DATETIME NULL COMMENT '绑定商超统一结算单时间' AFTER linku_partner_id;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'supplier_recon'
                     AND COLUMN_NAME = 'linku_ap_amount') THEN
        ALTER TABLE supplier_recon
            ADD COLUMN linku_ap_amount DECIMAL(20,2) NULL COMMENT '按商超申报单号集合复算的AP权威额' AFTER linku_bind_time;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'supplier_recon'
                     AND COLUMN_NAME = 'linku_ar_expense_amount') THEN
        ALTER TABLE supplier_recon
            ADD COLUMN linku_ar_expense_amount DECIMAL(20,2) NULL COMMENT '商超申报的AR费用额（FSSC不背书）' AFTER linku_ap_amount;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'supplier_recon'
                     AND COLUMN_NAME = 'linku_push_status') THEN
        ALTER TABLE supplier_recon
            ADD COLUMN linku_push_status VARCHAR(16) NOT NULL DEFAULT 'NONE' COMMENT 'NONE/BOUND/PUSHED/FAILED' AFTER linku_ar_expense_amount;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'supplier_recon'
                     AND COLUMN_NAME = 'linku_push_time') THEN
        ALTER TABLE supplier_recon
            ADD COLUMN linku_push_time DATETIME NULL COMMENT '最近一次权威金额回传成功时间' AFTER linku_push_status;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'supplier_recon'
                     AND COLUMN_NAME = 'linku_push_error') THEN
        ALTER TABLE supplier_recon
            ADD COLUMN linku_push_error VARCHAR(500) NULL COMMENT '最近一次回传失败原因（不含密钥）' AFTER linku_push_time;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'supplier_recon'
                     AND COLUMN_NAME = 'linku_push_try_count') THEN
        ALTER TABLE supplier_recon
            ADD COLUMN linku_push_try_count INT NOT NULL DEFAULT 0 COMMENT '回传尝试次数' AFTER linku_push_error;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'supplier_recon'
                     AND INDEX_NAME = 'uk_supplier_recon_linku') THEN
        ALTER TABLE supplier_recon
            ADD UNIQUE KEY uk_supplier_recon_linku (linku_recon_id);
    END IF;
END$$

DELIMITER ;

CALL fs_v16138_linku_market_push();
DROP PROCEDURE IF EXISTS fs_v16138_linku_market_push;

-- 执行后自检
DELIMITER $$

DROP PROCEDURE IF EXISTS fs_v16138_assert$$
CREATE PROCEDURE fs_v16138_assert()
BEGIN
    DECLARE col_cnt INT DEFAULT 0;
    DECLARE idx_cnt INT DEFAULT 0;

    SELECT COUNT(1) INTO col_cnt FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'supplier_recon'
       AND COLUMN_NAME IN ('linku_bind_time', 'linku_ap_amount', 'linku_ar_expense_amount',
                           'linku_push_status', 'linku_push_time', 'linku_push_error', 'linku_push_try_count');

    SELECT COUNT(1) INTO idx_cnt FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'supplier_recon'
       AND INDEX_NAME = 'uk_supplier_recon_linku';

    IF col_cnt <> 7 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'V1.6.138 自检失败：supplier_recon 绑定/推送列缺失';
    END IF;
    IF idx_cnt < 1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'V1.6.138 自检失败：uk_supplier_recon_linku 唯一索引不存在';
    END IF;
END$$

DELIMITER ;

CALL fs_v16138_assert();
DROP PROCEDURE IF EXISTS fs_v16138_assert;
