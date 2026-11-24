-- ============================================================
-- dao-api 对齐 Rust 版能力扩展迁移脚本
-- 日期: 2026-10-02
-- 内容:
--   1. channel_api_keys   渠道多 Key 池（Key 级权重/启停，加权轮换）
--   2. semantic_cache     语义缓存（规范化请求哈希精确命中）
--   3. prompt_templates   Prompt 模板管理
-- 执行方式: 对已有 waliapi 库执行本脚本（CREATE TABLE IF NOT EXISTS，可重复执行）
-- 说明: created_at/updated_at 等时间字段沿用本项目 varchar(64) 存储 ISO-8601 字符串的既有约定，与其他表保持一致
-- ============================================================

-- 1. 渠道多 Key 池
CREATE TABLE IF NOT EXISTS `channel_api_keys` (
  `id`         varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '主键ID',
  `channel_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '所属渠道ID',
  `name`       varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'Key名称/备注',
  `api_key`    varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '上游 API Key',
  `weight`     int DEFAULT 1 COMMENT '轮换权重（同渠道内加权随机）',
  `status`     tinyint DEFAULT 1 COMMENT '状态: 1=启用 0=停用',
  `created_at` varchar(64) DEFAULT NULL COMMENT '创建时间',
  `updated_at` varchar(64) DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_channel_api_keys_channel` (`channel_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='渠道多Key池';

-- 2. 语义缓存
CREATE TABLE IF NOT EXISTS `semantic_cache` (
  `id`           varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '主键ID',
  `cache_key`    varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '缓存键(SHA-256: model+规范化messages)',
  `model`        varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '请求模型',
  `request_body` mediumtext COLLATE utf8mb4_unicode_ci COMMENT '原始请求体',
  `response_body` mediumtext COLLATE utf8mb4_unicode_ci COMMENT '缓存的响应体',
  `prompt_tokens`     bigint DEFAULT 0 COMMENT '提示词tokens',
  `completion_tokens` bigint DEFAULT 0 COMMENT '补全tokens',
  `total_tokens`      bigint DEFAULT 0 COMMENT '总tokens',
  `hit_count`    bigint DEFAULT 0 COMMENT '命中次数',
  `created_at`   varchar(64) DEFAULT NULL COMMENT '创建时间',
  `last_hit_at`  varchar(64) DEFAULT NULL COMMENT '最后命中时间',
  `expires_at`   varchar(64) DEFAULT NULL COMMENT '过期时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_semantic_cache_key` (`cache_key`),
  KEY `idx_semantic_cache_expires` (`expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='语义缓存';

-- 3. Prompt 模板
CREATE TABLE IF NOT EXISTS `prompt_templates` (
  `id`          varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '主键ID',
  `name`        varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '模板名称',
  `description` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '描述',
  `template`    mediumtext COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '模板内容（支持 {{变量}} 占位）',
  `variables`   text COLLATE utf8mb4_unicode_ci COMMENT '变量列表(JSON数组)',
  `created_at`  varchar(64) DEFAULT NULL COMMENT '创建时间',
  `updated_at`  varchar(64) DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_prompt_templates_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Prompt模板';
