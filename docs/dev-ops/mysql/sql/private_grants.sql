-- 仅在 Compose 新库初始化的最后一步执行。应用无建表、授权及审计表改删权限。
REVOKE ALL PRIVILEGES ON daoapi.* FROM 'daoapi'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON daoapi.channels TO 'daoapi'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON daoapi.channel_api_keys TO 'daoapi'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON daoapi.api_keys TO 'daoapi'@'%';
GRANT SELECT, INSERT, UPDATE ON daoapi.model_prices TO 'daoapi'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON daoapi.prompt_templates TO 'daoapi'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON daoapi.semantic_cache TO 'daoapi'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON daoapi.request_logs TO 'daoapi'@'%';
GRANT SELECT, INSERT ON daoapi.request_log_attempts TO 'daoapi'@'%';
GRANT SELECT, INSERT, UPDATE ON daoapi.security_policy TO 'daoapi'@'%';
GRANT SELECT, INSERT, UPDATE ON daoapi.security_builtin_rules TO 'daoapi'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON daoapi.security_custom_rules TO 'daoapi'@'%';
GRANT SELECT, INSERT ON daoapi.security_findings TO 'daoapi'@'%';
GRANT SELECT, INSERT ON daoapi.audit_events TO 'daoapi'@'%';
