-- SPDX-License-Identifier: AGPL-3.0-or-later
-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE)
--
-- V1.6.129 回滚：只撤销本脚本新增的授权行，不动角色原有菜单。
-- 注意：若上线后有人手工给了同一条授权，本脚本会一并删掉（按 role+menu 精确匹配，风险可接受）。

DELETE rm FROM sys_role_menu rm
  JOIN sys_role r ON r.id = rm.role_id
 WHERE r.role_code = 'IT_ADMIN'
   AND rm.menu_id IN (16, 17, 18, 30, 212, 250, 259, 3383, 3969);

DELETE rm FROM sys_role_menu rm
  JOIN sys_role r ON r.id = rm.role_id
 WHERE r.role_code = 'INTERNAL_AUDITOR'
   AND rm.menu_id IN (3055);

DELETE rm FROM sys_role_menu rm
  JOIN sys_role r ON r.id = rm.role_id
 WHERE r.role_code = 'FM_ARCHIVIST'
   AND rm.menu_id IN (247, 248, 3299, 3300);

DELETE rm FROM sys_role_menu rm
  JOIN sys_role r ON r.id = rm.role_id
 WHERE r.role_code IN ('FIN_AR')
   AND rm.menu_id IN (3415);

DELETE rm FROM sys_role_menu rm
  JOIN sys_role r ON r.id = rm.role_id
 WHERE r.role_code IN ('TAX_MANAGER', 'TAX_RPT_STAFF')
   AND rm.menu_id IN (3075);
