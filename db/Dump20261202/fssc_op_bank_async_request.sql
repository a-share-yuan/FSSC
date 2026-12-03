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
-- Table structure for table `op_bank_async_request`
--

DROP TABLE IF EXISTS `op_bank_async_request`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `op_bank_async_request` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `tenant_id` bigint NOT NULL COMMENT '租户ID【多租户隔离字段】',
  `batch_id` bigint NOT NULL COMMENT '付款批次ID（母批ID；子批付款时为其自身ID）',
  `batch_no` varchar(64) NOT NULL COMMENT '批次号（幂等键组成1）',
  `sub_batch_seq` int DEFAULT NULL COMMENT '子批序号（幂等键组成2；母批为NULL）',
  `idempotency_key` varchar(160) NOT NULL COMMENT '幂等键：batchNo:subSeq。重发不得产生第二条扣账',
  `request_no` varchar(128) DEFAULT NULL COMMENT '提交银行时的银行流水/请求号（供查询用）',
  `query_state` varchar(20) NOT NULL DEFAULT 'QUERYING' COMMENT '查询态:QUERYING待查/PAID成功/FAILED失败/DEAD死信',
  `attempts` int NOT NULL DEFAULT '0' COMMENT '已查询次数',
  `next_query_at` datetime DEFAULT NULL COMMENT '下次查询时间（退避）',
  `last_bank_resp` varchar(1000) DEFAULT NULL COMMENT '最近一次银行查询响应（截断）',
  `finish_time` datetime DEFAULT NULL COMMENT '终态时间',
  `create_by` bigint DEFAULT NULL,
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint DEFAULT NULL,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `del_flag` tinyint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_bar_idem` (`idempotency_key`),
  KEY `idx_bar_claim` (`query_state`,`next_query_at`,`id`),
  KEY `idx_bar_tenant` (`tenant_id`,`id`)
) ENGINE=InnoDB AUTO_INCREMENT=9 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='银企异步查询结果表（OPT-34，默认关闭旁路）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `op_bank_async_request`
--

LOCK TABLES `op_bank_async_request` WRITE;
/*!40000 ALTER TABLE `op_bank_async_request` DISABLE KEYS */;
/*!40000 ALTER TABLE `op_bank_async_request` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-02 19:22:11
