-- 在已有 WaLiAPI 表的数据库上执行，将网关时间字段扩展到完整 ISO 8601 时间所需的长度。
ALTER TABLE `api_keys`
    MODIFY COLUMN `expires_at` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '过期时间(为空=永不过期)',
    MODIFY COLUMN `created_at` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建时间',
    MODIFY COLUMN `updated_at` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '更新时间';

ALTER TABLE `channels`
    MODIFY COLUMN `last_test_at` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '最后测试时间',
    MODIFY COLUMN `created_at` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建时间',
    MODIFY COLUMN `updated_at` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '更新时间';

ALTER TABLE `security_custom_rules`
    MODIFY COLUMN `created_at` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建时间',
    MODIFY COLUMN `updated_at` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '更新时间';

ALTER TABLE `security_findings`
    MODIFY COLUMN `created_at` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建时间';
