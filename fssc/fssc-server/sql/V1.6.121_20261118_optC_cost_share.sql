-- =====================================================================================
-- V1.6.121_20261118_optC_cost_share.sql
-- 目的：OPT-25 独立费用分摊单（COST_SHARE）。
--   ① 新表 exp_cost_share（源费用/总额/方式/状态/审批实例id，带 tenant_id）
--      ＋ exp_cost_share_line（承担组织/比例/金额/生成的报销单id）
--   ② 流程接入走通道①：wf_business_flow.node_json 种子（启动期 WfEngineFacade.deployBizFlows
--      自动 build BPMN 并部署）＋ wf_process_config 路由行
--   ③ 编号规则 COST_SHARE（缺规则时代码回落 CS+时间戳，不阻塞）
--   ④ 菜单：独立费用分摊（/expense/cost-share，挂「员工报销」下），权限点沿用既有
--      exp:share:list（读写权限见 CostShareController，不另造权限码）
-- 性质：DDL 用 CREATE TABLE IF NOT EXISTS；种子全部 NOT EXISTS 防重，可重复执行。
-- 执行方式：
--   mysql -h<host> -uroot -p <db> < V1.6.121_20261118_optC_cost_share.sql
-- 回滚：V1.6.121_20261118_optC_cost_share_rollback.sql
-- 生效：流程 BPMN 在应用下次启动时部署（deployBizFlows）；菜单授权后需重新登录。
-- =====================================================================================

-- ---------------------------------------------------------------------------
-- ① 分摊单头表
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS exp_cost_share (
    id                bigint        NOT NULL AUTO_INCREMENT,
    tenant_id         bigint        NOT NULL COMMENT '租户ID【多租户隔离字段】',
    share_no          varchar(32)   NOT NULL COMMENT '分摊单号',
    source_bill_id    bigint        DEFAULT NULL COMMENT '源费用单（exp_bill.id），可空＝无源单独立分摊',
    source_item_id    bigint        DEFAULT NULL COMMENT '源费用项（md_expense_item.id）',
    source_subject_id bigint        DEFAULT NULL COMMENT '源科目（md_subject.id）',
    company_id        bigint        DEFAULT NULL COMMENT '分摊发起组织（数据权限口径）',
    dept_id           bigint        DEFAULT NULL COMMENT '分摊发起部门',
    total_amount      decimal(20,2) NOT NULL COMMENT '分摊总金额',
    reason            varchar(500)  NOT NULL COMMENT '分摊事由',
    share_mode        varchar(10)   NOT NULL DEFAULT 'RATIO' COMMENT 'RATIO按比例(合计100%)/AMOUNT按金额(合计=总额)',
    status            varchar(20)   NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/EFFECTIVE/REJECTED/VOID',
    proc_inst_id      varchar(64)   DEFAULT NULL COMMENT 'Flowable流程实例ID',
    apply_user_id     bigint        DEFAULT NULL COMMENT '申请人',
    apply_user_name   varchar(64)   DEFAULT NULL COMMENT '申请人姓名（快照）',
    apply_time        datetime      DEFAULT NULL COMMENT '提交审批时间',
    effect_time       datetime      DEFAULT NULL COMMENT '审批通过生效时间',
    audit_remark      varchar(500)  DEFAULT NULL COMMENT '驳回意见',
    create_by         bigint        DEFAULT NULL,
    create_time       datetime      DEFAULT CURRENT_TIMESTAMP,
    update_by         bigint        DEFAULT NULL,
    update_time       datetime      DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    del_flag          tinyint       NOT NULL DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tenant_no (tenant_id, share_no),
    KEY idx_tenant_status (tenant_id, status),
    KEY idx_tenant_source (tenant_id, source_bill_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='独立费用分摊单（OPT-25）';

-- ---------------------------------------------------------------------------
-- ② 分摊承担行（一行＝一个目标承担组织）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS exp_cost_share_line (
    id            bigint        NOT NULL AUTO_INCREMENT,
    tenant_id     bigint        NOT NULL COMMENT '租户ID【多租户隔离字段】',
    share_id      bigint        NOT NULL COMMENT '分摊单ID（exp_cost_share.id）',
    company_id    bigint        NOT NULL COMMENT '目标承担组织（sys_company.id）',
    dept_id       bigint        DEFAULT NULL COMMENT '目标承担部门',
    share_ratio   decimal(9,2)  DEFAULT NULL COMMENT '分摊比例(%)，RATIO 模式合计=100',
    share_amount  decimal(20,2) NOT NULL COMMENT '分摊金额（RATIO 模式由比例推导，末行吸收尾差）',
    remark        varchar(200)  DEFAULT NULL,
    claim_bill_id bigint        DEFAULT NULL COMMENT '生效后生成的目标组织报销单（exp_bill.id）',
    create_by     bigint        DEFAULT NULL,
    create_time   datetime      DEFAULT CURRENT_TIMESTAMP,
    update_by     bigint        DEFAULT NULL,
    update_time   datetime      DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    del_flag      tinyint       NOT NULL DEFAULT '0',
    PRIMARY KEY (id),
    KEY idx_share (share_id),
    KEY idx_tenant_company (tenant_id, company_id),
    KEY idx_claim_bill (claim_bill_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='独立费用分摊承担行（OPT-25）';

-- ---------------------------------------------------------------------------
-- ③ 流程种子（通道①；角色映射：财务审核岗→FIN_AUDIT、财务经理→FIN_MANAGER）
-- ---------------------------------------------------------------------------
INSERT INTO wf_business_flow (tenant_id, flow_code, flow_name, biz_type, model_key, node_json, status, remark, create_time, del_flag)
SELECT t.id, 'COST_SHARE', '费用分摊审批', 'COST_SHARE', 'COST_SHARE',
       '[{"name":"财务审核","approver":"财务审核岗","key":"COST_SHARE_AUDIT"},{"name":"财务经理审批","approver":"财务经理","key":"COST_SHARE_MGR"}]',
       'NORMAL', '跨组织费用分摊：申请→审批→按承担行生成目标组织报销草稿（OPT-25）', NOW(), 0
  FROM pf_tenant t
 WHERE t.status = 'NORMAL' AND t.del_flag = 0
   AND NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, biz_type FROM wf_business_flow) z
                    WHERE z.tenant_id = t.id AND z.biz_type = 'COST_SHARE');

INSERT INTO wf_process_config (tenant_id, biz_type, sub_type, config_name, model_key, priority, status, remark, create_time, del_flag)
SELECT t.id, 'COST_SHARE', NULL, '费用分摊审批流程', 'COST_SHARE', 10, 'NORMAL', 'OPT-25 分摊单路由', NOW(), 0
  FROM pf_tenant t
 WHERE t.status = 'NORMAL' AND t.del_flag = 0
   AND NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, biz_type, model_key FROM wf_process_config) z
                    WHERE z.tenant_id = t.id AND z.biz_type = 'COST_SHARE' AND z.model_key = 'COST_SHARE');

-- ---------------------------------------------------------------------------
-- ④ 编号规则
-- ---------------------------------------------------------------------------
INSERT INTO sys_number_rule (tenant_id, rule_code, rule_name, prefix, date_format, seq_length, reset_cycle, step, status, remark, create_time, del_flag)
SELECT t.id, 'COST_SHARE', '费用分摊单号', 'CS', 'yyyyMMdd', 4, 'DAY', 1, 'NORMAL', 'OPT-25', NOW(), 0
  FROM pf_tenant t
 WHERE t.status = 'NORMAL' AND t.del_flag = 0
   AND NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, rule_code FROM sys_number_rule) z
                    WHERE z.tenant_id = t.id AND z.rule_code = 'COST_SHARE');

-- ---------------------------------------------------------------------------
-- ⑤ 菜单（权限点沿用既有 exp:share:list F 行，不新增权限码）
-- ---------------------------------------------------------------------------
INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '员工报销' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '独立费用分摊', 'C', '/expense/cost-share', 'expense/cost-share/index', 'exp:share:list',
       'Share', 'FC_EXPENSE', 'PC', 6, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM sys_menu WHERE path = '/expense/cost-share') z);

-- 已持有 exp:share:list 的角色补授本菜单（幂等）
INSERT INTO sys_role_menu (tenant_id, role_id, menu_id, create_by, create_time)
SELECT DISTINCT rm.tenant_id, rm.role_id, t.id, 1, NOW()
  FROM sys_role_menu rm
  JOIN sys_menu src
    ON src.id = rm.menu_id AND src.del_flag = 0 AND src.status = 1
   AND CONCAT(',', src.perms, ',') LIKE '%,exp:share:list,%'
  JOIN sys_menu t
    ON t.del_flag = 0 AND t.status = 1 AND t.path = '/expense/cost-share'
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, role_id, menu_id FROM sys_role_menu) x
                    WHERE x.tenant_id = rm.tenant_id AND x.role_id = rm.role_id AND x.menu_id = t.id);
