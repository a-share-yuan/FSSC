-- =====================================================================================
-- V1.6.119_20261118_optC_inv_change.sql
-- 目的：OPT-23 发票变更单审批（INV_CHANGE）。
--   ① 新表 inv_change_request（发票id/原值快照/新值/事由/状态/审批实例id，带 tenant_id）
--   ② 流程接入走通道①：wf_business_flow.node_json 种子（启动期 WfEngineFacade.deployBizFlows
--      经 WfBpmnTemplateService.build 自动生成 BPMN 并部署，key=bizType）＋
--      wf_process_config 路由行（biz_type→model_key，发起侧 resolveProcessKey 只认绑定表）
--   ③ 编号规则 INV_CHANGE（缺规则时代码回落 IC+时间戳，不阻塞）
--   ④ 菜单：发票变更申请（/invoice/change，挂发票管理 id≈215 下）＋权限点 inv:change，
--      并给已持有 inv:create / inv:correct 的角色补授（不替业务扩权给无关角色）
-- 性质：DDL 用 CREATE TABLE IF NOT EXISTS；种子全部 NOT EXISTS 防重，可重复执行。
-- 执行方式：
--   mysql -h<host> -uroot -p <db> < V1.6.119_20261118_optC_inv_change.sql
-- 回滚：V1.6.119_20261118_optC_inv_change_rollback.sql
-- 生效：流程 BPMN 在应用下次启动时部署（deployBizFlows）；权限写入登录令牌，需重新登录。
-- =====================================================================================

-- ---------------------------------------------------------------------------
-- ① 变更申请单表
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS inv_change_request (
    id              bigint        NOT NULL AUTO_INCREMENT,
    tenant_id       bigint        NOT NULL COMMENT '租户ID【多租户隔离字段】',
    change_no       varchar(32)   NOT NULL COMMENT '变更单号',
    invoice_id      bigint        NOT NULL COMMENT '发票ID（inv_invoice.id）',
    orig_net_amount decimal(20,2) DEFAULT NULL COMMENT '原不含税金额快照',
    orig_tax_amount decimal(20,2) DEFAULT NULL COMMENT '原税额快照',
    orig_amount     decimal(20,2) DEFAULT NULL COMMENT '原价税合计快照',
    new_net_amount  decimal(20,2) NOT NULL COMMENT '新不含税金额',
    new_tax_amount  decimal(20,2) NOT NULL COMMENT '新税额',
    new_amount      decimal(20,2) NOT NULL COMMENT '新价税合计',
    reason          varchar(500)  NOT NULL COMMENT '变更事由',
    status          varchar(20)   NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/APPROVED已生效/REJECTED',
    proc_inst_id    varchar(64)   DEFAULT NULL COMMENT 'Flowable流程实例ID',
    apply_user_id   bigint        DEFAULT NULL COMMENT '申请人',
    apply_time      datetime      DEFAULT NULL COMMENT '提交审批时间',
    effect_time     datetime      DEFAULT NULL COMMENT '审批通过生效时间',
    company_id      bigint        DEFAULT NULL COMMENT '所属公司（数据权限）',
    create_by       bigint        DEFAULT NULL,
    create_time     datetime      DEFAULT CURRENT_TIMESTAMP,
    update_by       bigint        DEFAULT NULL,
    update_time     datetime      DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    del_flag        tinyint       NOT NULL DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tenant_no (tenant_id, change_no),
    KEY idx_tenant_invoice (tenant_id, invoice_id),
    KEY idx_tenant_status (tenant_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='发票变更申请单（OPT-23）';

-- ---------------------------------------------------------------------------
-- ② 流程种子（通道①：node_json 为唯一事实源；审批角色中文名须在
--    WfBpmnTemplateService.ROLE_MAP 有映射：财务审核岗→FIN_AUDIT、财务经理→FIN_MANAGER）
-- ---------------------------------------------------------------------------
INSERT INTO wf_business_flow (tenant_id, flow_code, flow_name, biz_type, model_key, node_json, status, remark, create_time, del_flag)
SELECT t.id, 'INV_CHANGE', '发票变更审批', 'INV_CHANGE', 'INV_CHANGE',
       '[{"name":"财务审核","approver":"财务审核岗","key":"INV_CHANGE_AUDIT"},{"name":"财务经理审批","approver":"财务经理","key":"INV_CHANGE_MGR"}]',
       'NORMAL', '进项补录票金额变更：申请→审批→生效改值（OPT-23）', NOW(), 0
  FROM pf_tenant t
 WHERE t.status = 'NORMAL' AND t.del_flag = 0
   AND NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, biz_type FROM wf_business_flow) z
                    WHERE z.tenant_id = t.id AND z.biz_type = 'INV_CHANGE');

INSERT INTO wf_process_config (tenant_id, biz_type, sub_type, config_name, model_key, priority, status, remark, create_time, del_flag)
SELECT t.id, 'INV_CHANGE', NULL, '发票变更审批流程', 'INV_CHANGE', 10, 'NORMAL', 'OPT-23 变更单路由', NOW(), 0
  FROM pf_tenant t
 WHERE t.status = 'NORMAL' AND t.del_flag = 0
   AND NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, biz_type, model_key FROM wf_process_config) z
                    WHERE z.tenant_id = t.id AND z.biz_type = 'INV_CHANGE' AND z.model_key = 'INV_CHANGE');

-- ---------------------------------------------------------------------------
-- ③ 编号规则（与 EXP_CLAIM 等同形态：前缀+yyyyMMdd+4位日重置流水）
-- ---------------------------------------------------------------------------
INSERT INTO sys_number_rule (tenant_id, rule_code, rule_name, prefix, date_format, seq_length, reset_cycle, step, status, remark, create_time, del_flag)
SELECT t.id, 'INV_CHANGE', '发票变更单号', 'IC', 'yyyyMMdd', 4, 'DAY', 1, 'NORMAL', 'OPT-23', NOW(), 0
  FROM pf_tenant t
 WHERE t.status = 'NORMAL' AND t.del_flag = 0
   AND NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, rule_code FROM sys_number_rule) z
                    WHERE z.tenant_id = t.id AND z.rule_code = 'INV_CHANGE');

-- ---------------------------------------------------------------------------
-- ④ 菜单＋权限点（父级用 menu_name 子查询定位，不写死自增 id；格式照 optB_menu_invoice.sql）
-- ---------------------------------------------------------------------------
INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '发票管理' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '发票变更申请', 'C', '/invoice/change', 'invoice/change/index', 'inv:change',
       'Edit', 'FSSC_TAX', 'PC', 3, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM sys_menu WHERE path = '/invoice/change') z);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '发票管理' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '发票变更申请-操作', 'F', 'inv:change', '#',
       'FSSC_TAX', 'PC', 9012, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM sys_menu WHERE perms = 'inv:change' AND menu_type = 'F' AND del_flag = 0) z);

-- 给已持有 inv:create 或 inv:correct 的角色补授 inv:change（C/F 两行都授，幂等）
INSERT INTO sys_role_menu (tenant_id, role_id, menu_id, create_by, create_time)
SELECT DISTINCT rm.tenant_id, rm.role_id, t.id, 1, NOW()
  FROM sys_role_menu rm
  JOIN sys_menu src
    ON src.id = rm.menu_id AND src.del_flag = 0 AND src.status = 1
   AND (CONCAT(',', src.perms, ',') LIKE '%,inv:create,%'
        OR CONCAT(',', src.perms, ',') LIKE '%,inv:correct,%')
  JOIN sys_menu t
    ON t.del_flag = 0 AND t.status = 1 AND t.perms = 'inv:change'
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, role_id, menu_id FROM sys_role_menu) x
                    WHERE x.tenant_id = rm.tenant_id AND x.role_id = rm.role_id AND x.menu_id = t.id);