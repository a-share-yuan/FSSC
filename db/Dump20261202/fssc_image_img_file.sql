CREATE DATABASE  IF NOT EXISTS `fssc_image` /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci */ /*!80016 DEFAULT ENCRYPTION='N' */;
USE `fssc_image`;
-- MySQL dump 10.13  Distrib 8.0.46, for Win64 (x86_64)
--
-- Host: 192.168.3.8    Database: fssc_image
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
-- Table structure for table `img_file`
--

DROP TABLE IF EXISTS `img_file`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `img_file` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `tenant_id` bigint NOT NULL COMMENT '租户ID【多租户隔离字段】',
  `batch_id` bigint NOT NULL COMMENT '所属影像批次ID',
  `file_id` bigint DEFAULT NULL COMMENT '关联文件（sys_file），虚拟页可空',
  `page_type` varchar(20) DEFAULT 'NORMAL' COMMENT '页类型:FRONT正面/BACK反面/NORMAL普通',
  `page_no` int NOT NULL DEFAULT '1' COMMENT '页序号',
  `ocr_status` varchar(20) NOT NULL DEFAULT 'NONE' COMMENT 'OCR状态:NONE未识别/DOING识别中/DONE已识别/FAIL识别失败',
  `ocr_text` text COMMENT 'OCR识别全文',
  `biz_type` varchar(50) DEFAULT NULL COMMENT '识别后归类业务类型',
  `biz_id` bigint DEFAULT NULL COMMENT '关联业务单据ID',
  `verify_status` varchar(20) NOT NULL DEFAULT 'NONE' COMMENT '核验状态:NONE/PASS通过/BACK退回',
  `remark` varchar(500) DEFAULT NULL,
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `del_flag` tinyint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_tenant` (`tenant_id`),
  KEY `idx_tenant_batch` (`tenant_id`,`batch_id`),
  KEY `idx_if_tenant_bizid` (`tenant_id`,`biz_id`)
) ENGINE=InnoDB AUTO_INCREMENT=16 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='影像文件';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `img_file`
--

LOCK TABLES `img_file` WRITE;
/*!40000 ALTER TABLE `img_file` DISABLE KEYS */;
INSERT INTO `img_file` VALUES (2,1,2,4,'NORMAL',1,'NONE',NULL,'PAY',14,'NONE',' | 2026-11-19 P2-14：file_id 在 sys_file 中不存在（引用断裂），逻辑删除','2026-11-04 17:45:19','2026-11-19 20:22:25',1),(3,1,3,5,'NORMAL',1,'NONE',NULL,'PAY',14,'NONE',' | 2026-11-19 P2-14：file_id 在 sys_file 中不存在（引用断裂），逻辑删除','2026-11-04 17:45:46','2026-11-19 20:22:25',1);
/*!40000 ALTER TABLE `img_file` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-02 19:16:11
