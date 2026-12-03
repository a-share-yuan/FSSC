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
-- Table structure for table `md_print_template_set`
--

DROP TABLE IF EXISTS `md_print_template_set`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `md_print_template_set` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户ID【多租户隔离字段】',
  `set_code` varchar(64) NOT NULL COMMENT '模板套编码',
  `set_name` varchar(128) NOT NULL COMMENT '模板套名称',
  `biz_type` varchar(32) NOT NULL COMMENT '业务单据类型',
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '套内打印顺序',
  `status` varchar(16) NOT NULL DEFAULT 'ENABLED' COMMENT 'ENABLED/DISABLED',
  `remark` varchar(500) DEFAULT NULL COMMENT '备注',
  `create_by` bigint DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint DEFAULT NULL,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  `del_flag` tinyint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_pts_code` (`tenant_id`,`set_code`),
  KEY `idx_pts_tenant_biz` (`tenant_id`,`biz_type`,`status`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='打印模板套（一次打印多模板组合，如主单+明细+审批页）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `md_print_template_set`
--

LOCK TABLES `md_print_template_set` WRITE;
/*!40000 ALTER TABLE `md_print_template_set` DISABLE KEYS */;
INSERT INTO `md_print_template_set` VALUES (1,1,'PS_EXPENSE_CLAIM','费用报销打印套','EXPENSE_CLAIM',1,'ENABLED','一次打印：报销单主表(V1.4.82)',NULL,'2026-10-18 10:59:11',NULL,NULL,0),(2,1,'PS_CLAIM_FULL','报销整套（封面+明细）','EXPENSE_CLAIM',2,'ENABLED','一次打印：报销封面＋费用明细页（OPT-21）',NULL,'2026-11-17 16:37:31',NULL,NULL,0),(3,1,'PS_LOAN_FULL','借款整套（封面+明细）','LOAN',1,'ENABLED','一次打印：借款封面＋用途明细页（OPT-21）',NULL,'2026-11-17 16:37:31',NULL,NULL,0),(4,1,'PS_CORP_PAY_FULL','对公付款整套（封面+明细）','CORP_PAY',1,'ENABLED','一次打印：对公付款封面＋付款明细页（OPT-21）',NULL,'2026-11-17 16:37:31',NULL,NULL,0);
/*!40000 ALTER TABLE `md_print_template_set` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-02 19:26:22
