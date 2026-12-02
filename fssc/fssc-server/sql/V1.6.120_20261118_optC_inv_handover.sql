-- =====================================================================================
-- V1.6.120_20261118_optC_inv_handover.sql
-- 目的：OPT-24 发票交接单＋交接汇总（INV_HANDOVER）。
--   ① 新表 inv_handover（单号/移交方/接收方/状态/审批实例id）＋ inv_handover_line（份数/备注）
--   ② inv_invoice 增 custodian_id（保管经手人，最小字段；保管备注沿用 remark 追加留痕，
--      与批次B V1.6.113 的 medium/expire_date 联动：纸质票交接接收确认后写经手人＋【交接】备注）
--   ③ 流程接入走通道①：wf_business_flow.node_json 种子＋ wf_process_config 路由行
--   ④ 编号规则 INV_HANDOVER
--   ⑤ 菜单：发票交接单（/invoice/handover）＋发票交接汇总（/invoice/handover-summary），
--      挂发票管理（id≈215）下；权限点 inv:handover 补授给已持有 inv:list 的角色
-- 性质：DDL  guarded（已存在则跳过）；种子 NOT EXISTS 防重，可重复执行。
-- 执行方式：
--   mysql -h<host> -uroot -p <db> < V1.6.120_20261118_optC_inv_handover.sql
-- 回滚：V1.6.120_20261118_optC_inv_handover_rollback.sql
-- 生效：流程 BPMN 在应用下次启动时部署；权限写入登录令牌，需重新登录。
-- =====================================================================================

-- ---------------------------------------------------------------------------
-- ① 交接单头表
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS inv_handover (
    id            bigint       NOT NULL AUTO_INCREMENT,
    tenant_id     bigint       NOT NULL COMMENT '租户ID【多租户隔离字段】',
    handover_no   varchar(32)  NOT NULL COMMENT '交接单号',
    from_user_id  bigint       NOT NULL COMMENT '移交方（制单人）',
    from_dept_id  bigint       DEFAULT NULL COMMENT '移交方部门（汇总维度）',
    to_user_id    bigint       NOT NULL COMMENT '接收方（确认接收操作人）',
    to_dept_id    bigint       DEFAULT NULL COMMENT '接收方部门',
    handover_date date         NOT NULL COMMENT '制单日期（汇总按此归期间）',
    status        varchar(20)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/APPROVED待接收/RECEIVED已接收/REJECTED',
    proc_inst_id  varchar(64)  DEFAULT NULL COMMENT 'Flowable流程实例ID',
    confirm_time  datetime     DEFAULT NULL COMMENT '接收确认时间',
    remark        varchar(500) DEFAULT NULL,
    company_id    bigint       DEFAULT NULL COMMENT '所属公司（数据权限）',
    create_by     bigint       DEFAULT NULL,
    create_time   datetime     DEFAULT CURRENT_TIMESTAMP,
    update_by     bigint       DEFAULT NULL,
    update_time   datetime     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    del_flag      tinyint      NOT NULL DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tenant_no (tenant_id, handover_no),
    KEY idx_tenant_status (tenant_id, status),
    KEY idx_tenant_date (tenant_id, handover_date),
    KEY idx_to_user (tenant_id, to_user_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='发票交接单（OPT-24）';

-- ---------------------------------------------------------------------------
-- ② 交接单明细（一票一行，份数默认1）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS inv_handover_line (
    id          bigint       NOT NULL AUTO_INCREMENT,
    tenant_id   bigint       NOT NULL COMMENT '租户ID【多租户隔离字段】',
    handover_id bigint       NOT NULL COMMENT '交接单ID（inv_handover.id）',
    invoice_id  bigint       NOT NULL COMMENT '发票ID（inv_invoice.id）',
    copies      int          NOT NULL DEFAULT '1' COMMENT '交接份数',
    remark      varchar(200) DEFAULT NULL,
    create_by   bigint       DEFAULT NULL,
    create_time datetime     DEFAULT CURRENT_TIMESTAMP,
    update_by   bigint       DEFAULT NULL,
    update_time datetime     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    del_flag    tinyint      NOT NULL DEFAULT '0',
    PRIMARY KEY (id),
    KEY idx_handover (handover_id),
    KEY idx_tenant_invoice (tenant_id, invoice_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='发票交接单明细（OPT-24）';

-- ---------------------------------------------------------------------------
-- ③ inv_invoice.custodian_id（保管经手人；guarded，照 V1.6.113 形态）
-- ---------------------------------------------------------------------------
SET @sql := (
    SELECT IF(
        COUNT(*) = 0,
        'ALTER TABLE inv_invoice ADD COLUMN custodian_id bigint NULL COMMENT ''当前保管经手人（交接接收确认后写接收方）''',
        'SELECT ''skip: inv_invoice.custodian_id already exists'' AS note'
    )
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'inv_invoice'
      AND column_name = 'custodian_id'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------------
-- ④ 流程种子（通道①；角色映射：财务审核岗→FIN_AUDIT、财务经理→FIN_MANAGER）
-- ---------------------------------------------------------------------------
INSERT INTO wf_business_flow (tenant_id, flow_code, flow_name, biz_type, model_key, node_json, status, remark, create_time, del_flag)
SELECT t.id, 'INV_HANDOVER', '发票交接审批', 'INV_HANDOVER', 'INV_HANDOVER',
       '[{"name":"财务审核","approver":"财务审核岗","key":"INV_HANDOVER_AUDIT"},{"name":"财务经理审批","approver":"财务经理","key":"INV_HANDOVER_MGR"}]',
       'NORMAL', '纸质发票交接：制单→审批→接收确认→保管台账更新（OPT-24）', NOW(), 0
  FROM pf_tenant t
 WHERE t.status = 'NORMAL' AND t.del_flag = 0
   AND NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, biz_type FROM wf_business_flow) z
                    WHERE z.tenant_id = t.id AND z.biz_type = 'INV_HANDOVER');

INSERT INTO wf_process_config (tenant_id, biz_type, sub_type, config_name, model_key, priority, status, remark, create_time, del_flag)
SELECT t.id, 'INV_HANDOVER', NULL, '发票交接审批流程', 'INV_HANDOVER', 10, 'NORMAL', 'OPT-24 交接单路由', NOW(), 0
  FROM pf_tenant t
 WHERE t.status = 'NORMAL' AND t.del_flag = 0
   AND NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, biz_type, model_key FROM wf_process_config) z
                    WHERE z.tenant_id = t.id AND z.biz_type = 'INV_HANDOVER' AND z.model_key = 'INV_HANDOVER');

-- ---------------------------------------------------------------------------
-- ⑤ 编号规则
-- ---------------------------------------------------------------------------
INSERT INTO sys_number_rule (tenant_id, rule_code, rule_name, prefix, date_format, seq_length, reset_cycle, step, status, remark, create_time, del_flag)
SELECT t.id, 'INV_HANDOVER', '发票交接单号', 'IH', 'yyyyMMdd', 4, 'DAY', 1, 'NORMAL', 'OPT-24', NOW(), 0
  FROM pf_tenant t
 WHERE t.status = 'NORMAL' AND t.del_flag = 0
   AND NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, rule_code FROM sys_number_rule) z
                    WHERE z.tenant_id = t.id AND z.rule_code = 'INV_HANDOVER');

-- ---------------------------------------------------------------------------
-- ⑥ 菜单＋权限点（父级 menu_name 子查询定位；格式照 optB_menu_invoice.sql）
-- ---------------------------------------------------------------------------
INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '发票管理' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '发票交接单', 'C', '/invoice/handover', 'invoice/handover/index', 'inv:handover',
       'Switch', 'FSSC_TAX', 'PC', 4, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM sys_menu WHERE path = '/invoice/handover') z);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '发票管理' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '发票交接汇总', 'C', '/invoice/handover-summary', 'invoice/handover-summary/index', 'inv:handover',
       'DataAnalysis', 'FSSC_TAX', 'PC', 5, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM sys_menu WHERE path = '/invoice/handover-summary') z);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '发票管理' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '发票交接-操作', 'F', 'inv:handover', '#',
       'FSSC_TAX', 'PC', 9013, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM sys_menu WHERE perms = 'inv:handover' AND menu_type = 'F' AND del_flag = 0) z);

-- 给已持有 inv:list 的角色补授 inv:handover（台账可见者即可制单/接收；接收确认另有接收方本人守卫）
INSERT INTO sys_role_menu (tenant_id, role_id, menu_id, create_by, create_time)
SELECT DISTINCT rm.tenant_id, rm.role_id, t.id, 1, NOW()
  FROM sys_role_menu rm
  JOIN sys_menu src
    ON src.id = rm.menu_id AND src.del_flag = 0 AND src.status = 1
   AND CONCAT(',', src.perms, ',') LIKE '%,inv:list,%'
  JOIN sys_menu t
    ON t.del_flag = 0 AND t.status = 1 AND t.perms = 'inv:handover'
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, role_id, menu_id FROM sys_role_menu) x
                    WHERE x.tenant_id = rm.tenant_id AND x.role_id = rm.role_id AND x.menu_id = t.id);