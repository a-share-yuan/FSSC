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
-- Table structure for table `op_voucher_template_line`
--

DROP TABLE IF EXISTS `op_voucher_template_line`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `op_voucher_template_line` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint DEFAULT NULL COMMENT '租户',
  `template_id` bigint NOT NULL COMMENT '凭证模板ID（op_voucher_template.id）',
  `line_no` int NOT NULL COMMENT '行号（保存时重编；凭证分录行号＝line_no×10）',
  `direction` varchar(2) COLLATE utf8mb4_general_ci NOT NULL COMMENT '借贷方向 D借/C贷',
  `subject_source` varchar(10) COLLATE utf8mb4_general_ci NOT NULL COMMENT '科目来源 FIXED固定编码/FIELD单据字段',
  `subject_value` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT 'FIXED→科目编码；FIELD→单据字符串字段名（title/billNo/payeeName）',
  `amount_source` varchar(12) COLLATE utf8mb4_general_ci NOT NULL COMMENT '金额来源 FIXED_RATIO固定比例/FIELD单据金额字段',
  `amount_expr` varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT 'FIXED_RATIO→比例数值（×单据总额）；FIELD→金额字段名（totalAmount/taxAmount等）',
  `aux_dept` tinyint DEFAULT '0' COMMENT '辅助核算-部门 0否1是',
  `aux_project` tinyint DEFAULT '0' COMMENT '辅助核算-项目 0否1是',
  `aux_supplier` tinyint DEFAULT '0' COMMENT '辅助核算-供应商 0否1是',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_template_line` (`template_id`,`line_no`),
  KEY `idx_ovtl_tenant` (`tenant_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='凭证模板行定义（OPT-20 多行映射，整表重存无软删）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `op_voucher_template_line`
--

LOCK TABLES `op_voucher_template_line` WRITE;
/*!40000 ALTER TABLE `op_voucher_template_line` DISABLE KEYS */;
/*!40000 ALTER TABLE `op_voucher_template_line` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-02 19:18:48
