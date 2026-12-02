-- =====================================================================================
-- V1.6.110_20261117_optB_number_rule_seg.sql
-- 目的：编号规则多段引擎——新增段定义子表 sys_number_rule_seg。
-- 性质：纯增量 DDL（新建子表，不动 sys_number_rule / sys_number_seq 存量列与取号机制）。
--       无段定义的存量规则取号行为不变；有段定义时按 seg_order 升序拼装
--       （FIXED 固定值 / COMPANY 当前公司主数据编码 / DATE 日期 / SEQ 补零流水）。
-- 可重复执行：CREATE TABLE IF NOT EXISTS。
-- 执行方式：
--   mysql -h<host> -P3306 -uroot -p fssc < V1.6.110_20261117_optB_number_rule_seg.sql
-- 回滚：V1.6.110_20261117_optB_number_rule_seg_rollback.sql
-- 租户隔离：带 tenant_id，FsscTenantLineHandler 默认追加过滤（不在忽略名单）。
-- =====================================================================================

CREATE TABLE IF NOT EXISTS sys_number_rule_seg (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id   BIGINT       NOT NULL COMMENT '租户ID',
    rule_id     BIGINT       NOT NULL COMMENT '所属规则ID（sys_number_rule.id）',
    seg_order   INT          NOT NULL COMMENT '段序号，从1起按升序拼装',
    seg_type    VARCHAR(16)  NOT NULL COMMENT '段类型 FIXED固定值/COMPANY公司码/DATE日期/SEQ流水号',
    seg_value   VARCHAR(64)  NULL COMMENT 'FIXED=字面值；DATE=日期格式（如yyyyMM，空按yyyyMMdd）',
    seq_length  INT          NULL COMMENT 'SEQ段流水号位数（空沿用规则头seq_length）',
    reset_cycle VARCHAR(20)  NULL COMMENT 'SEQ段重置周期 NONE/DAY/MONTH/YEAR（空沿用规则头）',
    create_by   BIGINT       NULL COMMENT '创建人',
    create_time DATETIME     NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       NULL COMMENT '更新人',
    update_time DATETIME     NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    TINYINT      NOT NULL DEFAULT 0 COMMENT '软删标记 0正常',
    PRIMARY KEY (id),
    KEY idx_tenant_rule (tenant_id, rule_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '编号规则段定义（多段引擎子表）';

-- ---------------------------------------------------------------------------
-- 执行后自检：表存在且关键列齐备
-- ---------------------------------------------------------------------------
SELECT column_name, column_type, is_nullable, column_default
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND table_name = 'sys_number_rule_seg'
ORDER BY ordinal_position;