-- SPDX-License-Identifier: AGPL-3.0-or-later
-- Copyright 2026 The FSSC Project Authors (see LICENSE, NOTICE)
--
-- V1.6.130 回滚：撤销本脚本授的页面，并把菜单还原为软删（与执行前状态一致）。
-- 注意：若上线后有人手工给同一条授权，会一并删掉（按 role+menu 精确匹配）。

DELETE rm FROM sys_role_menu rm JOIN sys_role r ON r.id = rm.role_id
 WHERE r.role_code IN ('IT_ADMIN', 'CONFIG_ADMIN') AND rm.menu_id IN (255, 101, 19, 103, 102, 3080, 3079, 100);
DELETE rm FROM sys_role_menu rm JOIN sys_role r ON r.id = rm.role_id
 WHERE r.role_code IN ('INTERNAL_AUDITOR', 'FSSC_AUDITOR') AND rm.menu_id IN (3056);
DELETE rm FROM sys_role_menu rm JOIN sys_role r ON r.id = rm.role_id
 WHERE r.role_code IN ('FSSC_AUDITOR', 'CASHIER', 'RECON_CLERK', 'FUND_STAFF') AND rm.menu_id IN (108, 3077, 3059);
DELETE rm FROM sys_role_menu rm JOIN sys_role r ON r.id = rm.role_id
 WHERE r.role_code IN ('SCAN_STAFF') AND rm.menu_id IN (264, 242);
DELETE rm FROM sys_role_menu rm JOIN sys_role r ON r.id = rm.role_id
 WHERE r.role_code IN ('FM_ARCHIVIST') AND rm.menu_id IN (265);
DELETE rm FROM sys_role_menu rm JOIN sys_role r ON r.id = rm.role_id
 WHERE r.role_code IN ('BUDGET_MANAGER', 'BUDGET_EDITOR') AND rm.menu_id IN (316, 314, 312, 311, 3394, 310, 317, 315);
DELETE rm FROM sys_role_menu rm JOIN sys_role r ON r.id = rm.role_id
 WHERE r.role_code IN ('FIN_AP', 'CONTRACT_ADMIN', 'CONTRACT_MANAGER') AND rm.menu_id IN (320);

UPDATE sys_menu SET del_flag = 1
 WHERE menu_type = 'C'
   AND id IN (255, 101, 19, 103, 102, 3080, 3079, 100, 3056, 108, 3077, 3059,
              264, 242, 265, 316, 314, 312, 311, 3394, 310, 317, 315, 320, 3415, 3075);
