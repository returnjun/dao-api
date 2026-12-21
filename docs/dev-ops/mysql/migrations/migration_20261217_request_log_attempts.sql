-- 请在业务库执行。旧请求无法补录逐次尝试，删除请求时关联记录同步删除。
-- 已采用最小权限部署的实例，另为应用账号授予本表 SELECT 和 INSERT 权限。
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
