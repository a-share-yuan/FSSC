-- =====================================================================================
-- V1.6.123_20261118_optC_inter_apply.sql
-- 目的：OPT-27 内部往来申请流（GL_INTER_APPLY）。
--   ① 新表 gl_inter_apply（发起方/对方/期间/金额/状态/确认字段，带 tenant_id）
--   ② gl_inter_offset 增 source_apply_id（抵消对引用来源申请）
--   ③ 流程种子＋路由：发起方挂账申请 → 财务审核 → 财务经理 → 转「待对方确认」
--   ④ 编号规则 GL_INTER_APPLY
--   ⑤ 菜单：内部往来申请（/glex/inter-apply，挂「总账核算」下）＋权限点
--      gl:inter:apply（制单/提交/对账）与 gl:inter:confirm（对方确认）
-- 口径：本期一旦存在申请单，期末抵消只取「双方已确认」的申请；未确认对不进抵消。
-- 性质：DDL guarded；种子 NOT EXISTS 防重，可重复执行。
-- 执行方式：
--   mysql -h<host> -uroot -p <db> < V1.6.123_20261118_optC_inter_apply.sql
-- 回滚：V1.6.123_20261118_optC_inter_apply_rollback.sql
-- =====================================================================================

CREATE TABLE IF NOT EXISTS gl_inter_apply (
    id                bigint        NOT NULL AUTO_INCREMENT,
    tenant_id         bigint        NOT NULL COMMENT '租户ID【多租户隔离字段】',
    apply_no          varchar(32)   NOT NULL COMMENT '申请单号',
    period            varchar(6)    NOT NULL COMMENT '会计期间 yyyyMM',
    from_company_id   bigint        NOT NULL COMMENT '发起方（挂账方，应收方向）',
    to_company_id     bigint        NOT NULL COMMENT '对方（应付方向）',
    amount            decimal(20,2) NOT NULL COMMENT '往来金额',
    reason            varchar(500)  NOT NULL COMMENT '挂账事由',
    status            varchar(20)   NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/CONFIRMING/CONFIRMED/REJECTED/VOID',
    proc_inst_id      varchar(64)   DEFAULT NULL COMMENT 'Flowable流程实例ID',
    apply_user_id     bigint        DEFAULT NULL,
    apply_user_name   varchar(64)   DEFAULT NULL,
    apply_time        datetime      DEFAULT NULL,
    confirm_user_id   bigint        DEFAULT NULL COMMENT '对方确认人',
    confirm_user_name varchar(64)   DEFAULT NULL,
    confirm_time      datetime      DEFAULT NULL,
    confirm_remark    varchar(500)  DEFAULT NULL,
    offset_id         bigint        DEFAULT NULL COMMENT '期末抵消生成后回写应付侧 gl_inter_offset.id',
    audit_remark      varchar(500)  DEFAULT NULL,
    create_by         bigint        DEFAULT NULL,
    create_time       datetime      DEFAULT CURRENT_TIMESTAMP,
    update_by         bigint        DEFAULT NULL,
    update_time       datetime      DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    del_flag          tinyint       NOT NULL DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tenant_no (tenant_id, apply_no),
    KEY idx_tenant_period (tenant_id, period, status),
    KEY idx_tenant_pair (tenant_id, from_company_id, to_company_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='内部往来申请（OPT-27）';

-- gl_inter_offset.source_apply_id
SET @sql := (
    SELECT IF(
        COUNT(*) = 0,
        'ALTER TABLE gl_inter_offset ADD COLUMN source_apply_id bigint NULL COMMENT ''来源内部往来申请（gl_inter_apply.id）''',
        'SELECT ''skip: gl_inter_offset.source_apply_id already exists'' AS note'
    )
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'gl_inter_offset' AND column_name = 'source_apply_id'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 流程种子（通道①：node_json 为唯一事实源）
INSERT INTO wf_business_flow (tenant_id, flow_code, flow_name, biz_type, model_key, node_json, status, remark, create_time, del_flag)
SELECT t.id, 'GL_INTER_APPLY', '内部往来申请审批', 'GL_INTER_APPLY', 'GL_INTER_APPLY',
       '[{"name":"财务审核","approver":"财务审核岗","key":"GL_INTER_APPLY_AUDIT"},{"name":"财务经理审批","approver":"财务经理","key":"GL_INTER_APPLY_MGR"}]',
       'NORMAL', '内部往来：发起方挂账申请→内部审批→对方确认→期末抵消只引用已确认对（OPT-27）', NOW(), 0
  FROM pf_tenant t
 WHERE t.status = 'NORMAL' AND t.del_flag = 0
   AND NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, biz_type FROM wf_business_flow) z
                    WHERE z.tenant_id = t.id AND z.biz_type = 'GL_INTER_APPLY');

INSERT INTO wf_process_config (tenant_id, biz_type, sub_type, config_name, model_key, priority, status, remark, create_time, del_flag)
SELECT t.id, 'GL_INTER_APPLY', NULL, '内部往来申请流程', 'GL_INTER_APPLY', 10, 'NORMAL', 'OPT-27 内部往来路由', NOW(), 0
  FROM pf_tenant t
 WHERE t.status = 'NORMAL' AND t.del_flag = 0
   AND NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, biz_type, model_key FROM wf_process_config) z
                    WHERE z.tenant_id = t.id AND z.biz_type = 'GL_INTER_APPLY' AND z.model_key = 'GL_INTER_APPLY');

INSERT INTO sys_number_rule (tenant_id, rule_code, rule_name, prefix, date_format, seq_length, reset_cycle, step, status, remark, create_time, del_flag)
SELECT t.id, 'GL_INTER_APPLY', '内部往来申请单号', 'IA', 'yyyyMMdd', 4, 'DAY', 1, 'NORMAL', 'OPT-27', NOW(), 0
  FROM pf_tenant t
 WHERE t.status = 'NORMAL' AND t.del_flag = 0
   AND NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, rule_code FROM sys_number_rule) z
                    WHERE z.tenant_id = t.id AND z.rule_code = 'GL_INTER_APPLY');

-- 菜单（挂「总账核算」下）
INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '总账核算' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '内部往来申请', 'C', '/glex/inter-apply', 'glex/InterApply', 'gl:inter:apply',
       'Refresh', 'FSSC_GL', 'PC', 8, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM sys_menu WHERE path = '/glex/inter-apply') z);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '总账核算' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '内部往来申请-制单', 'F', 'gl:inter:apply', '#',
       'FSSC_GL', 'PC', 9016, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM sys_menu WHERE perms = 'gl:inter:apply' AND menu_type = 'F' AND del_flag = 0) z);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '总账核算' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '内部往来申请-确认', 'F', 'gl:inter:confirm', '#',
       'FSSC_GL', 'PC', 9017, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM sys_menu WHERE perms = 'gl:inter:confirm' AND menu_type = 'F' AND del_flag = 0) z);

-- 已持有「内部交易对冲」权限的角色补授本菜单与两个操作权限
INSERT INTO sys_role_menu (tenant_id, role_id, menu_id, create_by, create_time)
SELECT DISTINCT rm.tenant_id, rm.role_id, t.id, 1, NOW()
  FROM sys_role_menu rm
  JOIN sys_menu src
    ON src.id = rm.menu_id AND src.del_flag = 0 AND src.status = 1
   AND CONCAT(',', src.perms, ',') LIKE '%,gl:inter:offset,%'
  JOIN sys_menu t
    ON t.del_flag = 0 AND t.status = 1
   AND (t.path = '/glex/inter-apply' OR t.perms IN ('gl:inter:apply', 'gl:inter:confirm'))
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, role_id, menu_id FROM sys_role_menu) x
                    WHERE x.tenant_id = rm.tenant_id AND x.role_id = rm.role_id AND x.menu_id = t.id);

-- 对方确认权：按「公司财务负责人岗」补授（无 FIN_GL 的子公司也要能确认对方往来）
-- 只授确认权限点与页面，不给制单/提交权（避免同一角色自提自确认）
INSERT INTO sys_role_menu (tenant_id, role_id, menu_id, create_by, create_time)
SELECT r.tenant_id, r.id, m.id, 1, NOW()
  FROM sys_role r
  JOIN sys_menu m ON m.del_flag = 0 AND m.status = 1
   AND (m.path = '/glex/inter-apply' OR m.perms = 'gl:inter:confirm')
 WHERE r.del_flag = 0
   AND r.role_code IN ('FIN_MANAGER', 'BASE_FIN_MANAGER', 'BIZ_FIN_MANAGER', 'FSSC_AUDITOR', 'FSSC_SUPERVISOR', 'FIN_GL')
   AND NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, role_id, menu_id FROM sys_role_menu) x
                    WHERE x.tenant_id = r.tenant_id AND x.role_id = r.id AND x.menu_id = m.id);
