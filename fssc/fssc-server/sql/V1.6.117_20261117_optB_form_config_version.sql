-- =====================================================================================
-- V1.6.117_20261117_optB_form_config_version.sql
-- OPT-18 表单配置版本化：md_form_config 发布快照表。
--
-- 背景：md_form_config 无草稿态，保存即生效（运行时 FormBillService.requireConfig
--       只认 status=NORMAL 的当前行），改坏了无法追溯、无法回退。
-- 机制：新增/修改/回滚统一走 FormConfigService.publish（唯一生效点），
--       启用态每次发布追加一版快照；回滚＝以旧版 config_json 重新发布，
--       历史只追加不删除（回滚本身也留一版）。
--
-- 性质：DDL 可重放（CREATE TABLE IF NOT EXISTS）；存量配置补一版 v1 初始快照
--       （NOT EXISTS 护栏，重放不重复）。
-- 执行：mysql -h<host> -uroot -p --default-character-set=utf8mb4 <db> < 本文件
-- 回滚：V1.6.117_20261117_optB_form_config_version_rollback.sql
-- =====================================================================================

CREATE TABLE IF NOT EXISTS `md_form_config_version` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `tenant_id`    BIGINT       NOT NULL DEFAULT 0 COMMENT '租户ID【多租户隔离字段】',
  `config_id`    BIGINT       NOT NULL COMMENT '表单配置ID md_form_config.id',
  `version`      INT          NOT NULL COMMENT '版本号（同一配置内自增，从1起）',
  `config_json`  LONGTEXT     NULL COMMENT '发布时的配置JSON快照',
  `publish_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发布时间',
  `operator`     VARCHAR(64)  NULL COMMENT '发布人用户名',
  `create_by`    BIGINT       NULL,
  `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by`    BIGINT       NULL,
  `update_time`  DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
  `del_flag`     TINYINT      NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  -- 历史只追加、无删除入口，唯一键不含 del_flag 也不会撞软删行
  UNIQUE KEY `uk_fcv_tenant_cfg_ver` (`tenant_id`, `config_id`, `version`),
  KEY `idx_fcv_config` (`config_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='表单配置发布版本快照（OPT-18，历史只追加）';

-- 存量启用/停用配置各补一版 v1 初始快照：历史页打开即有底版，
-- 后续第一次修改发布即为 v2，回滚有目标。operator 记 system（建表前无发布人可考）。
INSERT INTO `md_form_config_version`
  (`tenant_id`, `config_id`, `version`, `config_json`, `publish_time`, `operator`, `create_time`, `del_flag`)
SELECT c.`tenant_id`, c.`id`, 1, c.`config_json`,
       COALESCE(c.`update_time`, c.`create_time`, NOW()), 'system', NOW(), 0
  FROM `md_form_config` c
 WHERE c.`del_flag` = 0
   AND NOT EXISTS (SELECT 1 FROM `md_form_config_version` v WHERE v.`config_id` = c.`id`);