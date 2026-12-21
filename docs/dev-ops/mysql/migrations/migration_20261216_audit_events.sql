-- 审计事件独立于请求日志和密钥。应用仅需对本表执行 INSERT、SELECT。
CREATE TABLE IF NOT EXISTS `audit_events` (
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
