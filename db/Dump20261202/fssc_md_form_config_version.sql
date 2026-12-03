CREATE DATABASE  IF NOT EXISTS `fssc` /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci */ /*!80016 DEFAULT ENCRYPTION='N' */;
USE `fssc`;
-- MySQL dump 10.13  Distrib 8.0.46, for Win64 (x86_64)
--
-- Host: 192.168.3.8    Database: fssc
-- ------------------------------------------------------
-- Server version	8.0.46-0ubuntu0.22.04.5

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

--
-- Table structure for table `md_form_config_version`
--

DROP TABLE IF EXISTS `md_form_config_version`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `md_form_config_version` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户ID【多租户隔离字段】',
  `config_id` bigint NOT NULL COMMENT '表单配置ID md_form_config.id',
  `version` int NOT NULL COMMENT '版本号（同一配置内自增，从1起）',
  `config_json` longtext COMMENT '发布时的配置JSON快照',
  `publish_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发布时间',
  `operator` varchar(64) DEFAULT NULL COMMENT '发布人用户名',
  `create_by` bigint DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint DEFAULT NULL,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  `del_flag` tinyint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_fcv_tenant_cfg_ver` (`tenant_id`,`config_id`,`version`),
  KEY `idx_fcv_config` (`config_id`)
) ENGINE=InnoDB AUTO_INCREMENT=14 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='表单配置发布版本快照（OPT-18，历史只追加）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `md_form_config_version`
--

LOCK TABLES `md_form_config_version` WRITE;
/*!40000 ALTER TABLE `md_form_config_version` DISABLE KEYS */;
INSERT INTO `md_form_config_version` VALUES (1,1,1,1,'{\"sections\":[\"概要\",\"会议信息\",\"分摊\",\"附件\"],\"needBudget\":true}','2026-11-07 18:59:38','system',NULL,'2026-11-17 16:24:20',NULL,NULL,0),(2,1,2,1,'{\"sections\":[\"概要\",\"出差信息\",\"分摊\",\"附件\"],\"needBudget\":true}','2026-11-07 18:59:38','system',NULL,'2026-11-17 16:24:20',NULL,NULL,0),(3,1,3,1,'{\"sections\":[\"概要\",\"培训信息\",\"分摊\",\"附件\"],\"needBudget\":true}','2026-11-07 18:59:38','system',NULL,'2026-11-17 16:24:20',NULL,NULL,0),(4,1,4,1,'{\"sections\":[\"概要\",\"费用明细\",\"分摊\",\"附件\"],\"needInvoice\":true}','2026-11-07 18:59:38','system',NULL,'2026-11-17 16:24:20',NULL,NULL,0),(5,1,5,1,'{\"sections\":[\"概要\",\"差旅明细\",\"分摊\",\"附件\"],\"needInvoice\":true}','2026-11-07 18:59:38','system',NULL,'2026-11-17 16:24:20',NULL,NULL,0),(6,1,6,1,'{\"sections\":[\"概要\",\"付款信息\",\"合同\",\"附件\"],\"needContract\":false}','2026-11-07 18:59:38','system',NULL,'2026-11-17 16:24:20',NULL,NULL,0),(7,1,7,1,'{\"sections\":[\"概要\",\"付款信息\",\"合同\",\"附件\"],\"needContract\":false}','2026-11-07 18:59:38','system',NULL,'2026-11-17 16:24:20',NULL,NULL,0),(8,1,8,1,'{\"sections\":[\"概要\",\"代收代付明细\",\"附件\"]}','2026-11-07 18:59:38','system',NULL,'2026-11-17 16:24:20',NULL,NULL,0),(9,1,9,1,'{\"sections\":[\"概要\",\"机票明细\",\"附件\"]}','2026-11-07 18:59:38','system',NULL,'2026-11-17 16:24:20',NULL,NULL,0),(10,1,10,1,'{\"sections\":[\"概要\",\"机票申请\",\"附件\"]}','2026-11-07 18:59:38','system',NULL,'2026-11-17 16:24:20',NULL,NULL,0),(11,1,11,1,'{\"sections\":[\"概要\",\"借款信息\",\"附件\"]}','2026-11-07 18:59:38','system',NULL,'2026-11-17 16:24:20',NULL,NULL,0),(12,1,12,1,'{\"sections\":[\"概要\",\"还款信息\",\"附件\"]}','2026-11-07 18:59:38','system',NULL,'2026-11-17 16:24:20',NULL,NULL,0),(13,1,14,1,NULL,'2026-11-07 19:00:23','system',NULL,'2026-11-17 16:24:20',NULL,NULL,0);
/*!40000 ALTER TABLE `md_form_config_version` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-02 19:21:50
