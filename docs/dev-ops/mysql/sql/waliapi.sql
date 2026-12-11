# ************************************************************
# Sequel Ace SQL dump
# 版本号： 20094
#
# https://sequel-ace.com/
# https://github.com/Sequel-Ace/Sequel-Ace
#
# 主机: 127.0.0.1 (MySQL 8.0.42)
# 数据库: waliapi
# 生成时间: 2026-08-09 10:32:45 +0000
# ************************************************************


/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
SET NAMES utf8mb4;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE='NO_AUTO_VALUE_ON_ZERO', SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;


# 转储表 api_keys
# ------------------------------------------------------------

DROP TABLE IF EXISTS `api_keys`;

CREATE TABLE `api_keys` (
  `id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '密钥ID',
  `name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '密钥名称',
  `key` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'API Key',
  `status` tinyint DEFAULT '1' COMMENT '状态: 0=禁用 1=启用',
  `allowed_models` text COLLATE utf8mb4_unicode_ci COMMENT '允许的模型列表(JSON数组, 为空=全部允许)',
  `allowed_channels` text COLLATE utf8mb4_unicode_ci COMMENT '允许的渠道列表(JSON数组, 为空=全部允许)',
  `quota_limit` bigint DEFAULT '0' COMMENT '额度上限(0=不限)',
  `quota_used` bigint DEFAULT '0' COMMENT '已用额度',
  `budget_limit_usd` decimal(30,12) NOT NULL DEFAULT 0 COMMENT '累计美元预算，0 表示不限',
  `spent_usd` decimal(30,12) NOT NULL DEFAULT 0 COMMENT '累计美元已用，含进行中的预扣',
  `expires_at` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '过期时间(为空=永不过期)',
  `created_at` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建时间',
  `updated_at` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_key` (`key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='API密钥表';

CREATE TABLE `model_prices` (
  `model` varchar(255) NOT NULL PRIMARY KEY,
  `input_usd_per_million` decimal(18,6) NOT NULL,
  `output_usd_per_million` decimal(18,6) NOT NULL,
  `max_input_tokens` int NOT NULL,
  `max_output_tokens` int NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

LOCK TABLES `api_keys` WRITE;
/*!40000 ALTER TABLE `api_keys` DISABLE KEYS */;

INSERT INTO `api_keys` (`id`, `name`, `key`, `status`, `allowed_models`, `allowed_channels`, `quota_limit`, `quota_used`, `expires_at`, `created_at`, `updated_at`)
VALUES
	('12af65dd-5746-42a9-825a-6e2e1e4d6391','wali','sk-dao-api-740chthn7bp9o38f07rc4zg2co2xvod6',1,'[]','[]',0,NULL,NULL,'2026-08-08T15:33:34.850534+08:00','2026-08-08T15:33:34.850572+08:00');

/*!40000 ALTER TABLE `api_keys` ENABLE KEYS */;
UNLOCK TABLES;


# 转储表 channels
# ------------------------------------------------------------

DROP TABLE IF EXISTS `channels`;

CREATE TABLE `channels` (
  `id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '渠道ID',
  `name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '渠道名称',
  `type` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '渠道类型(openai/anthropic/custom)',
  `base_url` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '上游基础URL',
  `api_key` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '上游API密钥',
  `models` text COLLATE utf8mb4_unicode_ci COMMENT '支持的模型列表(JSON数组)',
  `status` tinyint DEFAULT '1' COMMENT '状态: 0=禁用 1=启用',
  `priority` int DEFAULT '0' COMMENT '优先级(越大越优先)',
  `weight` int DEFAULT '1' COMMENT '权重(同优先级时负载均衡)',
  `config` text COLLATE utf8mb4_unicode_ci COMMENT '渠道额外配置(JSON)',
  `model_mapping` text COLLATE utf8mb4_unicode_ci COMMENT '模型名映射(JSON, key=请求模型 value=上游模型)',
  `last_test_at` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '最后测试时间',
  `last_test_ok` tinyint DEFAULT NULL COMMENT '最后测试结果: 0=失败 1=成功',
  `created_at` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建时间',
  `updated_at` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='渠道表';

LOCK TABLES `channels` WRITE;
/*!40000 ALTER TABLE `channels` DISABLE KEYS */;

INSERT INTO `channels` (`id`, `name`, `type`, `base_url`, `api_key`, `models`, `status`, `priority`, `weight`, `config`, `model_mapping`, `last_test_at`, `last_test_ok`, `created_at`, `updated_at`)
VALUES
	('db84da8a-0748-4cc1-812d-72f0a521d7bd','taotoken','openai','https://taotoken.net/api/v1','sk-zwonutpxqviyouhtwdfyqnatdclytsrlqsmfufxvfrzgs','[\"glm_for_coding\"]',1,0,1,'{}','{}',NULL,NULL,'2026-08-08T16:23:06.978594+08:00','2026-08-08T16:23:06.978656+08:00'),
	('e97f68e8-4fd1-4242-b142-8dec2129d257','itedus','openai','https://apis.itedus.cn/v1','sk-DO9FUq3RppLZebyNE0030c89F8E34f4a94C235262e7bF483','[\"gpt-4.1\",\"text-embedding-3-small\"]',1,0,1,'{}','{}',NULL,NULL,'2026-08-08T15:33:24.432478+08:00','2026-08-08T15:33:24.432517+08:00');

/*!40000 ALTER TABLE `channels` ENABLE KEYS */;
UNLOCK TABLES;


# 转储表 request_logs
# ------------------------------------------------------------

DROP TABLE IF EXISTS `request_logs`;

CREATE TABLE `request_logs` (
  `id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '日志ID',
  `seq` bigint NOT NULL AUTO_INCREMENT COMMENT '自增序列号',
  `api_key_id` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'API密钥ID',
  `api_key_name` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'API密钥名称',
  `channel_id` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '渠道ID',
  `channel_name` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '渠道名称',
  `model` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '请求模型',
  `upstream_model` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '上游实际模型',
  `mode` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '调用模式(chat/completion/embedding)',
  `protocol_type` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '协议类型(http/sse/websocket)',
  `stream` tinyint DEFAULT '0' COMMENT '是否流式: 0=否 1=是',
  `is_retry` tinyint DEFAULT '0' COMMENT '是否重试: 0=否 1=是',
  `status_code` int DEFAULT NULL COMMENT 'HTTP状态码',
  `prompt_tokens` bigint DEFAULT '0' COMMENT '提示词Token数',
  `completion_tokens` bigint DEFAULT '0' COMMENT '完成Token数',
  `total_tokens` bigint DEFAULT '0' COMMENT '总Token数',
  `duration_ms` bigint DEFAULT '0' COMMENT '耗时(毫秒)',
  `risk_level` varchar(16) COLLATE utf8mb4_unicode_ci DEFAULT 'Clean' COMMENT '风险等级(Clean/Low/Medium/High/Critical)',
  `risk_score` int DEFAULT '0' COMMENT '风险评分',
  `risk_summary` text COLLATE utf8mb4_unicode_ci COMMENT '风险摘要',
  `security_action` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT 'Allow' COMMENT '安全动作(Allow/Sanitize/Block)',
  `sanitized` tinyint DEFAULT '0' COMMENT '是否已脱敏: 0=否 1=是',
  `blocked_reason` text COLLATE utf8mb4_unicode_ci COMMENT '阻断原因',
  `client_ip` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '客户端IP',
  `error_message` text COLLATE utf8mb4_unicode_ci COMMENT '错误信息',
  `request_body` mediumtext COLLATE utf8mb4_unicode_ci COMMENT '请求体',
  `response_choices` mediumtext COLLATE utf8mb4_unicode_ci COMMENT '响应内容',
  `trace_id` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '链路追踪ID',
  `created_at` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_seq` (`seq`),
  KEY `idx_created_at` (`created_at`),
  KEY `idx_api_key` (`api_key_id`),
  KEY `idx_channel` (`channel_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='请求日志表';

LOCK TABLES `request_logs` WRITE;
/*!40000 ALTER TABLE `request_logs` DISABLE KEYS */;

INSERT INTO `request_logs` (`id`, `seq`, `api_key_id`, `api_key_name`, `channel_id`, `channel_name`, `model`, `upstream_model`, `mode`, `protocol_type`, `stream`, `is_retry`, `status_code`, `prompt_tokens`, `completion_tokens`, `total_tokens`, `duration_ms`, `risk_level`, `risk_score`, `risk_summary`, `security_action`, `sanitized`, `blocked_reason`, `client_ip`, `error_message`, `request_body`, `response_choices`, `trace_id`, `created_at`)
VALUES
	('617f844fad9a4308ba9a6954be7b44ed',1,'sk-dao-api-740chthn7bp9o38f07rc4zg2co2xvod6',NULL,'e97f68e8-4fd1-4242-b142-8dec2129d257','itedus','gpt-4.1','gpt-4.1','chat','openai',0,0,200,13,24,37,3984,'Clean',0,'No security findings.','Allow',0,NULL,'127.0.0.1',NULL,'{\"model\":\"gpt-4.1\",\"messages\":[{\"role\":\"user\",\"content\":\"Hello, how are you?\"}],\"stream\":false}','[{\"finish_reason\":\"stop\",\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"Hello! I\'m just a program, but I\'m here and ready to help you. How can I assist you today?\"}}]','617f844fad9a4308ba9a6954be7b44ed','2026-08-08 15:40:58');

/*!40000 ALTER TABLE `request_logs` ENABLE KEYS */;
UNLOCK TABLES;


# 转储表 security_builtin_rules
# ------------------------------------------------------------

DROP TABLE IF EXISTS `security_builtin_rules`;

CREATE TABLE `security_builtin_rules` (
  `id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '规则ID',
  `rule_id` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '规则唯一标识',
  `category` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '安全分类',
  `name` varchar(256) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '规则名称',
  `severity` varchar(16) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '严重级别',
  `pattern` text COLLATE utf8mb4_unicode_ci COMMENT '匹配模式/正则表达式',
  `action` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '处置动作(Allow/Sanitize/Block)',
  `title` varchar(256) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '规则标题(兼容字段)',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '规则描述',
  `toggle_key` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '开关配置键',
  `enabled` tinyint DEFAULT '1' COMMENT '是否启用: 0=否 1=是',
  `created_at` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建时间',
  `updated_at` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rule_id` (`rule_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='内置安全规则';



# 转储表 security_custom_rules
# ------------------------------------------------------------

DROP TABLE IF EXISTS `security_custom_rules`;

CREATE TABLE `security_custom_rules` (
  `id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '规则ID',
  `rule_type` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '规则类型(regex/keyword/semantic)',
  `category` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '安全分类',
  `name` varchar(256) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '规则名称',
  `pattern` text COLLATE utf8mb4_unicode_ci COMMENT '匹配模式/正则表达式',
  `severity` varchar(16) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '严重级别',
  `action` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '处置动作(Allow/Sanitize/Block)',
  `enabled` tinyint DEFAULT '1' COMMENT '是否启用: 0=否 1=是',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '规则描述',
  `created_at` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建时间',
  `updated_at` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='自定义安全规则';



# 转储表 security_findings
# ------------------------------------------------------------

DROP TABLE IF EXISTS `security_findings`;

CREATE TABLE `security_findings` (
  `id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '发现ID',
  `log_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '关联请求日志ID',
  `phase` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '检测阶段(request/response)',
  `category` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '安全分类',
  `rule_id` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '触发的规则ID',
  `severity` varchar(16) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '严重级别(Info/Low/Medium/High/Critical)',
  `title` varchar(256) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发现标题',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '详细描述',
  `location` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发现位置',
  `evidence_masked` text COLLATE utf8mb4_unicode_ci COMMENT '脱敏后的证据',
  `evidence_hash` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '证据哈希',
  `action` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '处置动作(Allow/Sanitize/Block)',
  `created_at` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_log_id` (`log_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='安全发现表';



/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;
/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
