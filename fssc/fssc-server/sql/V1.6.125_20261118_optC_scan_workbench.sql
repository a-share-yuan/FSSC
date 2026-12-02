-- =====================================================================================
-- V1.6.125_20261118_optC_scan_workbench.sql
-- 目的：OPT-29 扫描工作台＋扫码审批。
--   ① wf_node_config 增 node_type（APPROVE 默认 / SCAN 扫描确认）：扫描节点唯一真相源，
--      与「流程设置 → 节点配置」同源，不另建配置表
--   ② 新表 wf_scan_task（从 wf_task 镜像同步的扫描任务池，扫描完成落 SCANNED）
--   ③ 菜单：扫描工作台（/image/scan-workbench，挂「影像管理」下）＋权限点
--      scan:list（看板/扫码定位）与 scan:confirm（扫描确认/扫码审批）
-- 口径：未配置扫描节点的租户工作台为空、不产生副作用；扫码审批复用既有 completeByBill。
-- 性质：DDL 用 CREATE TABLE IF NOT EXISTS；种子 NOT EXISTS 防重，可重复执行。
-- 执行方式：
--   mysql -h<host> -uroot -p <db> < V1.6.125_20261118_optC_scan_workbench.sql
-- 回滚：V1.6.125_20261118_optC_scan_workbench_rollback.sql
-- =====================================================================================

-- ---------------------------------------------------------------------------
-- ① wf_node_config.node_type（扫描节点标记；guarded）
--    实体 WfNodeConfig 已声明该列并由 WfNodeConfigResolver.scanNodeKeys() 读取，
--    缺列会让节点配置查询整表报 Unknown column，必须与实体同批落库。
-- ---------------------------------------------------------------------------
SET @sql := (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE wf_node_config ADD COLUMN node_type varchar(20) NULL DEFAULT ''APPROVE'' COMMENT ''节点类型：APPROVE普通审批/SCAN扫描确认（纯元数据，引擎流转不读）''',
        'SELECT ''skip: wf_node_config.node_type already exists'' AS note')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'wf_node_config' AND column_name = 'node_type'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS wf_scan_task (
    id             bigint        NOT NULL AUTO_INCREMENT,
    tenant_id      bigint        NOT NULL COMMENT '租户ID【多租户隔离字段】',
    task_id        varchar(64)   NOT NULL COMMENT 'Flowable任务ID（wf_task.task_id）',
    proc_inst_id   varchar(64)   DEFAULT NULL COMMENT '流程实例ID',
    model_key      varchar(64)   DEFAULT NULL,
    node_key       varchar(64)   DEFAULT NULL,
    node_name      varchar(100)  DEFAULT NULL,
    biz_type       varchar(40)   DEFAULT NULL,
    biz_id         bigint        DEFAULT NULL,
    biz_no         varchar(64)   DEFAULT NULL,
    title          varchar(300)  DEFAULT NULL,
    amount         decimal(20,2) DEFAULT NULL,
    status         varchar(20)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING待扫描/SCANNED扫描完成/DONE已在别处办结',
    scan_user_id   bigint        DEFAULT NULL,
    scan_user_name varchar(64)   DEFAULT NULL,
    scan_time      datetime      DEFAULT NULL,
    remark         varchar(500)  DEFAULT NULL,
    create_by      bigint        DEFAULT NULL,
    create_time    datetime      DEFAULT CURRENT_TIMESTAMP,
    update_by      bigint        DEFAULT NULL,
    update_time    datetime      DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    del_flag       tinyint       NOT NULL DEFAULT '0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tenant_task (tenant_id, task_id),
    KEY idx_tenant_status (tenant_id, status),
    KEY idx_tenant_biz (tenant_id, biz_type, biz_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='扫描任务池（OPT-29）';

-- ---------------------------------------------------------------------------
-- 菜单：扫描工作台（挂「影像管理」下）
-- ---------------------------------------------------------------------------
INSERT INTO sys_menu (parent_id, menu_name, menu_type, path, component, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '影像管理' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '扫描工作台', 'C', '/image/scan-workbench', 'image/ScanWorkbench', 'scan:list',
       'Camera', 'FSSC_IMAGE', 'PC', 3, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM sys_menu WHERE path = '/image/scan-workbench') z);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '影像管理' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '扫描工作台-查询', 'F', 'scan:list', '#',
       'FSSC_IMAGE', 'PC', 9018, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM sys_menu WHERE perms = 'scan:list' AND menu_type = 'F' AND del_flag = 0) z);

INSERT INTO sys_menu (parent_id, menu_name, menu_type, perms, icon,
                      feature_code, terminal, sort, visible, status, create_time, del_flag)
SELECT (SELECT id FROM (SELECT id FROM sys_menu WHERE menu_name = '影像管理' AND del_flag = 0 ORDER BY id LIMIT 1) p),
       '扫描工作台-确认', 'F', 'scan:confirm', '#',
       'FSSC_IMAGE', 'PC', 9019, 1, 1, NOW(), 0
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM sys_menu WHERE perms = 'scan:confirm' AND menu_type = 'F' AND del_flag = 0) z);

-- 已持有影像批次权限的角色补授扫描工作台（同一作业面：影像岗）
INSERT INTO sys_role_menu (tenant_id, role_id, menu_id, create_by, create_time)
SELECT DISTINCT rm.tenant_id, rm.role_id, t.id, 1, NOW()
  FROM sys_role_menu rm
  JOIN sys_menu src
    ON src.id = rm.menu_id AND src.del_flag = 0 AND src.status = 1
   AND CONCAT(',', src.perms, ',') LIKE '%,image:batch:list,%'
  JOIN sys_menu t
    ON t.del_flag = 0 AND t.status = 1
   AND (t.path = '/image/scan-workbench' OR t.perms IN ('scan:list', 'scan:confirm'))
 WHERE NOT EXISTS (SELECT 1 FROM (SELECT tenant_id, role_id, menu_id FROM sys_role_menu) x
                    WHERE x.tenant_id = rm.tenant_id AND x.role_id = rm.role_id AND x.menu_id = t.id);
