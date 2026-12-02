-- =====================================================================================
-- V1.6.128_20261118_ext_channels_and_async_bank.sql
-- 目的：集团外部系统适配通道（NC/ERP、OA）模板 + 银企异步闭环基础设施（OPT-34）。
--   ① ext_interface_config 预置 NC(ERP) / OA 两条停用模板行——客户接入时只需填
--      api_url/凭据并置 ENABLED，走既有 ConnectorFacade 通用网关，零代码改动。
--   ② 银企异步闭环：op_pay_batch 增 pay_state/status 之外的异步状态列 + 轮询结果表；
--      默认关闭（fssc.bank.async.enabled=false，同步主链逐字不变），
--      启用后由查询 job 轮询银行结果回写，幂等键=批次号+子批号。
--
-- [注意]  资金主链：本迁移只建「基础设施 + 默认关闭的旁路」，不改现有同步付款逻辑。
--   真正启用异步模式 + 资金真跑（重发不重复扣账 probe）须单独资金窗人工放行。
-- 性质：DDL/NOT EXISTS guarded，可重复执行。
-- 回滚：V1.6.128_20261118_ext_channels_and_async_bank_rollback.sql
-- =====================================================================================

-- ① NC(ERP) 通道模板（停用）
INSERT INTO ext_interface_config
    (tenant_id, category, interface_name, interface_code, provider, api_url, status, is_default, remark, create_time)
SELECT 1, 'ERP', 'NC财务系统对接（财务接口通道NC）', 'NC_ERP', 'YONYOU', NULL, 'DISABLED', 0,
       '集团NC凭证/往来回写通道模板。接入：填 api_url + api_key/api_secret 并置 ENABLED；报文翻译由外部网关承担，业务侧经 ConnectorFacade 调用。',
       NOW()
WHERE NOT EXISTS (SELECT 1 FROM (SELECT * FROM ext_interface_config) x
                  WHERE x.tenant_id=1 AND x.interface_code='NC_ERP' AND x.del_flag=0);

-- ① OA 通道模板（停用）
INSERT INTO ext_interface_config
    (tenant_id, category, interface_name, interface_code, provider, api_url, status, is_default, remark, create_time)
SELECT 1, 'OTHER', '集团OA对接（统一身份/审批回写）', 'OA_GROUP', 'GENERIC', NULL, 'DISABLED', 0,
       '集团OA通道模板。SSO 走 sso.* 参数；审批结果回写本通道。接入：填 api_url + 凭据并置 ENABLED。',
       NOW()
WHERE NOT EXISTS (SELECT 1 FROM (SELECT * FROM ext_interface_config) x
                  WHERE x.tenant_id=1 AND x.interface_code='OA_GROUP' AND x.del_flag=0);

-- ② 银企异步查询请求表（默认无行；启用异步模式后每批一条）
CREATE TABLE IF NOT EXISTS op_bank_async_request (
    id              bigint        NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id       bigint        NOT NULL COMMENT '租户ID【多租户隔离字段】',
    batch_id        bigint        NOT NULL COMMENT '付款批次ID（母批ID；子批付款时为其自身ID）',
    batch_no        varchar(64)   NOT NULL COMMENT '批次号（幂等键组成1）',
    sub_batch_seq   int           DEFAULT NULL COMMENT '子批序号（幂等键组成2；母批为NULL）',
    idempotency_key varchar(160)  NOT NULL COMMENT '幂等键：batchNo:subSeq。重发不得产生第二条扣账',
    request_no      varchar(128)  DEFAULT NULL COMMENT '提交银行时的银行流水/请求号（供查询用）',
    query_state     varchar(20)   NOT NULL DEFAULT 'QUERYING' COMMENT '查询态:QUERYING待查/PAID成功/FAILED失败/DEAD死信',
    attempts        int           NOT NULL DEFAULT '0' COMMENT '已查询次数',
    next_query_at   datetime      DEFAULT NULL COMMENT '下次查询时间（退避）',
    last_bank_resp  varchar(1000) DEFAULT NULL COMMENT '最近一次银行查询响应（截断）',
    finish_time     datetime      DEFAULT NULL COMMENT '终态时间',
    create_by       bigint        DEFAULT NULL,
    create_time     datetime      DEFAULT CURRENT_TIMESTAMP,
    update_by       bigint        DEFAULT NULL,
    update_time     datetime      DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    del_flag        tinyint       NOT NULL DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_bar_idem (idempotency_key),
    KEY idx_bar_claim (query_state, next_query_at, id),
    KEY idx_bar_tenant (tenant_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='银企异步查询结果表（OPT-34，默认关闭旁路）';
