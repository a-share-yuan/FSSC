-- SPDX-License-Identifier: AGPL-3.0-or-later
-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE)
--
-- V1.6.130（2026-11-19）G 全业务上线验收 · 被软删的页面菜单复位 + 岗位授页
--
-- 背景（G全业务上线验收实测报告_20261119）：
--   库内 79 个 menu_type='C' 的页面菜单处于 del_flag=1（软删），其中一大批**没有替代页**：
--     * /system/config(255)、/system/number(101)、/system/dict(19)、/system/message(103)、
--       /system/notice(102)、/system/sod-check(3080)、/system/job-heartbeat(3079)、/system/file(100)
--       ⇒ G11「系统管理 20 页仅 5 页可达」（P1-04）
--     * /audit/trail(3056) ⇒ 审计 2 页 0 可达（P1-04）
--     * /sharing/statement(108) 银行流水、/bank/slip(3077) 银企回单、/bank/reconcile-sheet(3059) 未达账
--       ⇒ G5.4/G5.5「100002 无银行流水菜单、无法导入」（P1-07）
--     * /image/task(264)、/image/exception(242) ⇒ G8.1/G8.2「任务池无认领入口」（P2-12）
--     * /budget/{adjust,period,org,category,type,item,occupy,scheme} ⇒ G7.4/G7.5 维度页 0 条/无权限（P2-11）
--     * /contract/pay-query(320) ⇒ G9.2 合同付款查询（P1-06）
--     * /invoice/issue(3415)、/invoice/certify(3075) ⇒ G3.2 / G5.8 只能直敲路由（P2-01/P2-08）
--
--   这些页面在 sys_role_menu 里**一条授权都没有**（不是"删了角色授权"，是从来没授过），
--   所以只改 del_flag 仍不会出现在任何人的菜单里 —— 本脚本两步都做：先复位菜单，再按岗位授页。
--
-- 口径：
--   * 只复位**没有替代页**的页面；被 /cfg/*、/receivable/* 工作台合并不再单列的（如 /master/*、
--     /arflow/*）**不动**，避免同一功能在菜单里出现两份；
--   * 授页按手册点名的岗位走（G5→共享会计、G7→预算管理员、G8→扫描岗、G9.2→应付会计、G11→系统管理员），
--     只给页面（C），不给增删改按钮，按钮权仍按各自岗位既有授权；
--   * 幂等：UPDATE 只命中 del_flag=1 的行；授权走 INSERT IGNORE（uk_tenant_role_menu 兜重）。
-- 回滚：V1.6.130_..._rollback.sql（删本脚本的授权并把菜单还原为软删）。

-- ① 复位页面菜单（status 一并置 1，避免"复位了但停用"仍不可见）
UPDATE sys_menu
   SET del_flag = 0, status = 1
 WHERE del_flag = 1
   AND menu_type = 'C'
   AND id IN (
       255, 101, 19, 103, 102, 3080, 3079, 100,          -- 系统管理 8 页
       3056,                                             -- 审计轨迹
       108, 3077, 3059,                                  -- 银行流水 / 银企回单 / 未达账调节表
       264, 242, 265,                                    -- 影像任务 / 异常处理 / 系统设置
       316, 314, 312, 311, 3394, 310, 317, 315,           -- 预算 8 页
       320,                                              -- 合同付款查询
       3415, 3075                                        -- 销售开票 / 进项发票认证
   );

-- ② 系统管理 8 页 → 系统管理员（G11.1 的 100078/宋强）＋ 数据配置管理员
INSERT IGNORE INTO sys_role_menu (tenant_id, role_id, menu_id, create_time)
SELECT r.tenant_id, r.id, m.id, NOW()
  FROM sys_role r
  JOIN sys_menu m ON m.id IN (255, 101, 19, 103, 102, 3080, 3079, 100)
 WHERE r.role_code IN ('IT_ADMIN', 'CONFIG_ADMIN')
   AND r.del_flag = 0;

-- ③ 审计轨迹 → 内审经理 ＋ 共享会计（G15.1 的旁证账号 100002 就是共享会计）
INSERT IGNORE INTO sys_role_menu (tenant_id, role_id, menu_id, create_time)
SELECT r.tenant_id, r.id, m.id, NOW()
  FROM sys_role r
  JOIN sys_menu m ON m.id IN (3056)
 WHERE r.role_code IN ('INTERNAL_AUDITOR', 'FSSC_AUDITOR')
   AND r.del_flag = 0;

-- ④ 银行三页（流水/回单/未达账）→ 共享会计（G5.4 的 100002）＋ 出纳 ＋ 对账专员 ＋ 资金岗
INSERT IGNORE INTO sys_role_menu (tenant_id, role_id, menu_id, create_time)
SELECT r.tenant_id, r.id, m.id, NOW()
  FROM sys_role r
  JOIN sys_menu m ON m.id IN (108, 3077, 3059)
 WHERE r.role_code IN ('FSSC_AUDITOR', 'CASHIER', 'RECON_CLERK', 'FUND_STAFF')
   AND r.del_flag = 0;

-- ⑤ 影像任务 / 异常处理 → 财务扫描岗（G8 的 100031）；影像系统设置 → 档案管理员
INSERT IGNORE INTO sys_role_menu (tenant_id, role_id, menu_id, create_time)
SELECT r.tenant_id, r.id, m.id, NOW()
  FROM sys_role r
  JOIN sys_menu m ON m.id IN (264, 242)
 WHERE r.role_code IN ('SCAN_STAFF')
   AND r.del_flag = 0;

INSERT IGNORE INTO sys_role_menu (tenant_id, role_id, menu_id, create_time)
SELECT r.tenant_id, r.id, m.id, NOW()
  FROM sys_role r
  JOIN sys_menu m ON m.id IN (265)
 WHERE r.role_code IN ('FM_ARCHIVIST')
   AND r.del_flag = 0;

-- ⑥ 预算 8 页 → 预算管理员（G7.4 的 100035）＋ 预算编制岗
INSERT IGNORE INTO sys_role_menu (tenant_id, role_id, menu_id, create_time)
SELECT r.tenant_id, r.id, m.id, NOW()
  FROM sys_role r
  JOIN sys_menu m ON m.id IN (316, 314, 312, 311, 3394, 310, 317, 315)
 WHERE r.role_code IN ('BUDGET_MANAGER', 'BUDGET_EDITOR')
   AND r.del_flag = 0;

-- ⑦ 合同付款查询 → 应付会计（G9.2 的 100110）＋ 合同管理岗
INSERT IGNORE INTO sys_role_menu (tenant_id, role_id, menu_id, create_time)
SELECT r.tenant_id, r.id, m.id, NOW()
  FROM sys_role r
  JOIN sys_menu m ON m.id IN (320)
 WHERE r.role_code IN ('FIN_AP', 'CONTRACT_ADMIN', 'CONTRACT_MANAGER')
   AND r.del_flag = 0;
