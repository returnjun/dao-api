-- 重复执行不重置管理员策略，不改动旧日志正文。
CREATE TABLE IF NOT EXISTS `security_policy` (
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

SET @add_audit_version = IF(
  EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
    AND table_name = 'request_logs' AND column_name = 'audit_version'),
  'SELECT 1', 'ALTER TABLE request_logs ADD COLUMN audit_version tinyint NOT NULL DEFAULT 0'
);
PREPARE dao_audit_ddl FROM @add_audit_version;
EXECUTE dao_audit_ddl;
DEALLOCATE PREPARE dao_audit_ddl;

-- 仅将能精确关联到现有密钥的旧引用替换为 ID，保留关联关系。
UPDATE request_logs r JOIN api_keys k ON BINARY r.api_key_id = BINARY k.`key`
SET r.api_key_id = k.id
WHERE r.audit_version = 0 AND r.api_key_id <> k.id;
