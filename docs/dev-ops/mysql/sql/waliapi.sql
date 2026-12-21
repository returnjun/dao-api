-- 仅用于新建空库。已有实例请执行 migrations 下对应的升级脚本。
-- 初始化脚本不包含用户数据、项目密钥、渠道凭据及请求样例。
SET NAMES utf8mb4;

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

CREATE TABLE `channels` (
  `id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '渠道ID',
  `name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '渠道名称',
  `type` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '渠道类型(openai/anthropic/custom)',
  `base_url` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '上游基础URL',
  `api_key` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '上游API密钥',
  `models` text COLLATE utf8mb4_unicode_ci COMMENT '支持的模型列表(JSON数组)',
  `model_sync_state` mediumtext COLLATE utf8mb4_unicode_ci COMMENT '模型目录同步与连续缺失时间',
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
  `audit_version` tinyint NOT NULL DEFAULT 0 COMMENT '0 旧记录，1 已执行日志脱敏',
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

CREATE TABLE IF NOT EXISTS `request_log_attempts` (
  `log_id` varchar(64) NOT NULL,
  `attempt_no` int NOT NULL,
  `channel_id` varchar(64) DEFAULT NULL,
  `channel_name` varchar(128) DEFAULT NULL,
  `upstream_model` varchar(128) DEFAULT NULL,
  `protocol` varchar(32) DEFAULT NULL,
  `stream` tinyint NOT NULL,
  `status_code` int NOT NULL,
  `error_code` varchar(128) DEFAULT NULL,
  `error_param` varchar(160) DEFAULT NULL,
  `upstream_request_id` varchar(160) DEFAULT NULL,
  `duration_ms` bigint NOT NULL,
  `retryable` tinyint NOT NULL,
  `switched` tinyint NOT NULL,
  `output_started` tinyint NOT NULL,
  `adjustments` varchar(512) DEFAULT NULL,
  PRIMARY KEY (`log_id`, `attempt_no`),
  CONSTRAINT `fk_attempt_request` FOREIGN KEY (`log_id`) REFERENCES `request_logs` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='渠道逐次尝试（仅诊断元数据）';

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

CREATE TABLE `security_policy` (
  `id` tinyint NOT NULL,
  `version` bigint NOT NULL DEFAULT 0,
  `enabled` tinyint NOT NULL,
  `mode` varchar(16) NOT NULL,
  `scan_unicode` tinyint NOT NULL,
  `scan_tools` tinyint NOT NULL,
  `scan_network` tinyint NOT NULL,
  `scan_response` tinyint NOT NULL,
  `redact_secrets` tinyint NOT NULL,
  `block_on_critical` tinyint NOT NULL,
  `log_content` tinyint NOT NULL DEFAULT 0,
  `retention_days` int NOT NULL DEFAULT 30,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='网关全局安全策略';

CREATE TABLE `audit_events` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `created_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `actor` varchar(96) NOT NULL,
  `action` varchar(64) NOT NULL,
  `target` varchar(96) NOT NULL,
  `result` varchar(16) NOT NULL,
  `trace_id` char(32) NOT NULL,
  `client_ip` varchar(64) NOT NULL,
  `detail` varchar(160) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_audit_trace` (`trace_id`),
  KEY `idx_audit_created` (`created_at`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='安全审计事件（追加写入）';
