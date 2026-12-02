-- SPDX-License-Identifier: AGPL-3.0-or-later
-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE)
--
-- V1.6.129（2026-11-19）G 全业务上线验收 · 权限-路由缺口补齐
--
-- 背景（G全业务上线验收实测报告_20261119 §三 P1-04 / P1-05）：
--   1) 手册 G11 指定的「系统管理员 100078/宋强」持 IT_ADMIN 角色，但 system 20 页只开得出
--      参数/字典/编号/文件/日志等 11 页；用户管理、角色管理、组织机构、职位、会计期间、
--      供应商、运行状态、外部接口配置、组织人员同步 9 页全部重定向回工作台。
--      系统管理员管理不了用户/角色/组织，等于系统管理整域不可用。
--   2) 手册 G11.5 的审计 2 页（数据一致性 / 审计轨迹）在 INTERNAL_AUDITOR 上缺「数据一致性」，
--      内审经理点进去被挡。
--   3) 手册 G9.4c 的调阅审批指定人 330023/万娜持 FM_ARCHIVIST（档案管理员），
--      缺 sharing:task:list ⇒ 任务池/工单处理 4030，Task_4 只能由提单人韩敏代领代批（越权办理）。
--
-- 处置口径：
--   * 只补「读面入口」——C 类菜单页（进得去、看得见），不补 create/update/delete 按钮；
--   * 不补合规域（COMPLIANCE_ADMIN 已齐）、不给 IT_ADMIN 补合规/审计页——合规与内审是独立岗位，
--     越界授权会破坏三权分立；
--   * FM_ARCHIVIST 补任务池两页 + 接单/办结两枚按钮：档案调阅审批本身就是作业池任务，
--     只给「看」不给「接单/办结」等于还是办不了。
--
-- 幂等：sys_role_menu 有 uk_tenant_role_menu(tenant_id, role_id, menu_id)，用 INSERT IGNORE 兜重。
-- 回滚：V1.6.129_20261119_g11_role_page_grants_rollback.sql（只删本脚本插入的行）。

-- ① IT_ADMIN：9 个系统管理页（用户/角色/组织/职位/会计期间/供应商/运行状态/外部接口/组织人员同步）
INSERT IGNORE INTO sys_role_menu (tenant_id, role_id, menu_id, create_time)
SELECT r.tenant_id, r.id, m.id, NOW()
  FROM sys_role r
  JOIN sys_menu m
    ON m.id IN (16, 17, 18, 30, 212, 250, 259, 3383, 3969)
 WHERE r.role_code = 'IT_ADMIN'
   AND r.del_flag = 0;

-- ② INTERNAL_AUDITOR：审计 › 数据一致性（audit:reconcile:list）
INSERT IGNORE INTO sys_role_menu (tenant_id, role_id, menu_id, create_time)
SELECT r.tenant_id, r.id, m.id, NOW()
  FROM sys_role r
  JOIN sys_menu m
    ON m.id IN (3055)
 WHERE r.role_code = 'INTERNAL_AUDITOR'
   AND r.del_flag = 0;

-- ③ FM_ARCHIVIST：任务池管理 / 工单处理（sharing:task:list）＋ 工单接单 / 工单办结
--    没有这两页，档案调阅审批的指定人连任务都看不到，只能被代领代批。
INSERT IGNORE INTO sys_role_menu (tenant_id, role_id, menu_id, create_time)
SELECT r.tenant_id, r.id, m.id, NOW()
  FROM sys_role r
  JOIN sys_menu m
    ON m.id IN (247, 248, 3299, 3300)
 WHERE r.role_code = 'FM_ARCHIVIST'
   AND r.del_flag = 0;

-- ④ 销售开票页（G3.2 / P2-01）
--    sys_menu 3415(/invoice/issue) 建了页但 **一个角色都没授**，而按钮权 inv:issue 通过
--    3772「销售开票（补门）」只授给了 FIN_AR ⇒ 持牌人也只在菜单里看不到入口，只能直敲路由。
--    这里把页面补授给持牌角色，权限口径不变（仍是 inv:issue）。
INSERT IGNORE INTO sys_role_menu (tenant_id, role_id, menu_id, create_time)
SELECT r.tenant_id, r.id, m.id, NOW()
  FROM sys_role r
  JOIN sys_menu m
    ON m.id IN (3415)
 WHERE r.role_code IN ('FIN_AR')
   AND r.del_flag = 0;

-- ⑤ 进项发票认证页（G5.8 / P2-08）
--    同上：3075(/invoice/certify) 零授权，按钮权 inv:certify 只挂在 F 类 3636 上，
--    税务经理 100032/汤嘉伟能认证却看不到菜单。
INSERT IGNORE INTO sys_role_menu (tenant_id, role_id, menu_id, create_time)
SELECT r.tenant_id, r.id, m.id, NOW()
  FROM sys_role r
  JOIN sys_menu m
    ON m.id IN (3075)
 WHERE r.role_code IN ('TAX_MANAGER', 'TAX_RPT_STAFF')
   AND r.del_flag = 0;
