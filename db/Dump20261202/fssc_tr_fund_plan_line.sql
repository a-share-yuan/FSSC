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
-- Table structure for table `tr_fund_plan_line`
--

DROP TABLE IF EXISTS `tr_fund_plan_line`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `tr_fund_plan_line` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint NOT NULL,
  `plan_id` bigint NOT NULL COMMENT '资金计划ID（tr_fund_plan.id）',
  `line_no` int NOT NULL COMMENT '行号（保存时按顺序重编）',
  `direction` varchar(10) NOT NULL COMMENT '收付方向 IN收/OUT付',
  `counterparty_name` varchar(128) DEFAULT NULL COMMENT '往来单位名称（文本）',
  `supplier_id` bigint DEFAULT NULL COMMENT '往来单位档案ID（md_supplier.id，归集 id 优先/名称回退）',
  `bank_account_text` varchar(128) DEFAULT NULL COMMENT '银行账户（文本，计划阶段账户可能未定）',
  `amount` decimal(20,2) NOT NULL COMMENT '计划金额（对齐 tr_fund_plan 精度）',
  `expect_date` date DEFAULT NULL COMMENT '预计收付日期',
  `fund_project_id` bigint DEFAULT NULL COMMENT '资金计划项目ID（md_fund_project.id）',
  `actual_amount` decimal(20,2) NOT NULL DEFAULT '0.00' COMMENT '已执行实际数（付款回写累加，编制入参强制清零）',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_fund_plan_line_plan` (`plan_id`),
  KEY `idx_fund_plan_line_tenant` (`tenant_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='资金计划明细行（OPT-19，整表重存无软删）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `tr_fund_plan_line`
--

LOCK TABLES `tr_fund_plan_line` WRITE;
/*!40000 ALTER TABLE `tr_fund_plan_line` DISABLE KEYS */;
/*!40000 ALTER TABLE `tr_fund_plan_line` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-02 19:24:37
