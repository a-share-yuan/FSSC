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
-- Table structure for table `sys_notify_outbox`
--

DROP TABLE IF EXISTS `sys_notify_outbox`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_notify_outbox` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键（兼作消费顺序号）',
  `tenant_id` bigint NOT NULL COMMENT '租户ID【多租户隔离字段】',
  `channel` varchar(16) NOT NULL COMMENT '渠道:WECOM企微/MAIL邮件/SMS短信',
  `user_id` bigint DEFAULT NULL COMMENT '接收用户ID（邮件/短信按用户取地址）',
  `target` varchar(256) DEFAULT NULL COMMENT '直投目标（webhook/邮箱/手机号，脱敏存储）',
  `title` varchar(500) DEFAULT NULL COMMENT '通知标题',
  `content` text COMMENT '通知正文',
  `link_url` varchar(500) DEFAULT NULL COMMENT '跳转链接',
  `biz_type` varchar(50) DEFAULT NULL COMMENT '业务域（与biz_id成对定位单据）',
  `biz_id` bigint DEFAULT NULL COMMENT '业务单据ID',
  `idempotency_key` varchar(200) NOT NULL COMMENT '幂等键（唯一）：channel:userId/目标:时间戳微秒:序号',
  `status` varchar(16) NOT NULL DEFAULT 'PENDING' COMMENT '状态:PENDING待发送/SENT已发送/DEAD死信',
  `attempts` int NOT NULL DEFAULT '0' COMMENT '已尝试次数',
  `next_retry_at` datetime DEFAULT NULL COMMENT '下次可发送时间（退避；NULL=立即）',
  `sent_time` datetime DEFAULT NULL COMMENT '发送成功时刻',
  `last_error` varchar(1000) DEFAULT NULL COMMENT '最后一次失败原因（截断）',
  `create_by` bigint DEFAULT NULL,
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '入队时刻（积压年龄按它算）',
  `update_by` bigint DEFAULT NULL,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `del_flag` tinyint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_no_idem` (`idempotency_key`),
  KEY `idx_no_claim` (`status`,`next_retry_at`,`id`),
  KEY `idx_no_tenant` (`tenant_id`,`id`)
) ENGINE=InnoDB AUTO_INCREMENT=1618 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='通知外部渠道异步发件箱';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `sys_notify_outbox`
--

LOCK TABLES `sys_notify_outbox` WRITE;
/*!40000 ALTER TABLE `sys_notify_outbox` DISABLE KEYS */;
/*!40000 ALTER TABLE `sys_notify_outbox` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-02 19:49:30
