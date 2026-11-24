-- ============================================================
-- 迁移脚本：API Key 实时速率限制（参考 ai-mcp-gateway 限流域设计）
-- 日期: 2026-10-02
-- 说明: 为 api_keys 表新增 rate_limit 字段，实现数据面实时限流。
--       语义为"每分钟允许的请求数(RPM)":
--         NULL / 0 = 不限速（默认，保持与 Rust 版行为对等）
--         > 0      = 按 Guava RateLimiter 令牌桶限速，超限返回 429
-- 执行方式: 对已有 waliapi 库执行一次即可。
-- 注意: MySQL 8 不支持 ADD COLUMN IF NOT EXISTS，
--       重复执行会报 Duplicate column name 错误，属预期，可忽略。
-- ============================================================

ALTER TABLE `api_keys`
  ADD COLUMN `rate_limit` int DEFAULT 0 COMMENT '速率限制(次/分钟, 0或NULL=不限)' AFTER `quota_used`;
