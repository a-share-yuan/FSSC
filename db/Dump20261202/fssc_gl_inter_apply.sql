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
-- Table structure for table `gl_inter_apply`
--

DROP TABLE IF EXISTS `gl_inter_apply`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `gl_inter_apply` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint NOT NULL COMMENT '租户ID【多租户隔离字段】',
  `apply_no` varchar(32) NOT NULL COMMENT '申请单号',
  `period` varchar(6) NOT NULL COMMENT '会计期间 yyyyMM',
  `from_company_id` bigint NOT NULL COMMENT '发起方（挂账方，应收方向）',
  `to_company_id` bigint NOT NULL COMMENT '对方（应付方向）',
  `amount` decimal(20,2) NOT NULL COMMENT '往来金额',
  `reason` varchar(500) NOT NULL COMMENT '挂账事由',
  `status` varchar(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/CONFIRMING/CONFIRMED/REJECTED/VOID',
  `proc_inst_id` varchar(64) DEFAULT NULL COMMENT 'Flowable流程实例ID',
  `apply_user_id` bigint DEFAULT NULL,
  `apply_user_name` varchar(64) DEFAULT NULL,
  `apply_time` datetime DEFAULT NULL,
  `confirm_user_id` bigint DEFAULT NULL COMMENT '对方确认人',
  `confirm_user_name` varchar(64) DEFAULT NULL,
  `confirm_time` datetime DEFAULT NULL,
  `confirm_remark` varchar(500) DEFAULT NULL,
  `offset_id` bigint DEFAULT NULL COMMENT '期末抵消生成后回写应付侧 gl_inter_offset.id',
  `audit_remark` varchar(500) DEFAULT NULL,
  `create_by` bigint DEFAULT NULL,
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint DEFAULT NULL,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `del_flag` tinyint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tenant_no` (`tenant_id`,`apply_no`),
  KEY `idx_tenant_period` (`tenant_id`,`period`,`status`),
  KEY `idx_tenant_pair` (`tenant_id`,`from_company_id`,`to_company_id`)
) ENGINE=InnoDB AUTO_INCREMENT=16 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='内部往来申请（OPT-27）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `gl_inter_apply`
--

LOCK TABLES `gl_inter_apply` WRITE;
/*!40000 ALTER TABLE `gl_inter_apply` DISABLE KEYS */;
/*!40000 ALTER TABLE `gl_inter_apply` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-02 19:50:22
