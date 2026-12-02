-- =====================================================================================
-- V1.6.127_20261118_notify_outbox.sql
-- 目的：待办/通知外部渠道（企微/邮件/短信）异步化——事务性发件箱。
--   站内信仍同步落库（必达，待办列表依赖）；慢渠道（网络调用）写本表由调度消费，
--   失败退避重试、超限死信，不拖累审批/发起主链（集团规模下的异步解耦）。
-- 性质：DDL guarded，可重复执行。不新增菜单/权限（纯基础设施表）。
-- 执行：mysql -h<host> -uroot -p --database=fssc < V1.6.127_20261118_notify_outbox.sql
-- 回滚：V1.6.127_20261118_notify_outbox_rollback.sql
-- =====================================================================================

CREATE TABLE IF NOT EXISTS sys_notify_outbox (
    id              bigint        NOT NULL AUTO_INCREMENT COMMENT '主键（兼作消费顺序号）',
    tenant_id       bigint        NOT NULL COMMENT '租户ID【多租户隔离字段】',
    channel         varchar(16)   NOT NULL COMMENT '渠道:WECOM企微/MAIL邮件/SMS短信',
    user_id         bigint        DEFAULT NULL COMMENT '接收用户ID（邮件/短信按用户取地址）',
    target          varchar(256)  DEFAULT NULL COMMENT '直投目标（webhook/邮箱/手机号，脱敏存储）',
    title           varchar(500)  DEFAULT NULL COMMENT '通知标题',
    content         text          DEFAULT NULL COMMENT '通知正文',
    link_url        varchar(500)  DEFAULT NULL COMMENT '跳转链接',
    biz_type        varchar(50)   DEFAULT NULL COMMENT '业务域（与biz_id成对定位单据）',
    biz_id          bigint        DEFAULT NULL COMMENT '业务单据ID',
    idempotency_key varchar(200)  NOT NULL COMMENT '幂等键（唯一）：channel:userId/目标:时间戳微秒:序号',
    status          varchar(16)   NOT NULL DEFAULT 'PENDING' COMMENT '状态:PENDING待发送/SENT已发送/DEAD死信',
    attempts        int           NOT NULL DEFAULT '0' COMMENT '已尝试次数',
    next_retry_at   datetime      DEFAULT NULL COMMENT '下次可发送时间（退避；NULL=立即）',
    sent_time       datetime      DEFAULT NULL COMMENT '发送成功时刻',
    last_error      varchar(1000) DEFAULT NULL COMMENT '最后一次失败原因（截断）',
    create_by       bigint        DEFAULT NULL,
    create_time     datetime      DEFAULT CURRENT_TIMESTAMP COMMENT '入队时刻（积压年龄按它算）',
    update_by       bigint        DEFAULT NULL,
    update_time     datetime      DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    del_flag        tinyint       NOT NULL DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_no_idem (idempotency_key),
    KEY idx_no_claim (status, next_retry_at, id),
    KEY idx_no_tenant (tenant_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='通知外部渠道异步发件箱';

-- 置数：租户参数开关缺省关闭（代码侧 default true，仅当显式配 false 才关闭；此行仅作可见性）
-- 不强制 INSERT，避免覆盖客户已有配置。代码读 sys_config.notify.async.enabled，缺省视为 true。
