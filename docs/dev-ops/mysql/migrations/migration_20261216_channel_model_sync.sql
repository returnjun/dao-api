-- 同步状态不随管理台配置导入/导出，也不进入代理请求的热路径。
SET @daoapi_sync_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.columns
            WHERE table_schema = DATABASE() AND table_name = 'channels' AND column_name = 'model_sync_state'),
    'DO 0',
    'ALTER TABLE channels ADD COLUMN model_sync_state MEDIUMTEXT NULL'
);
PREPARE daoapi_sync_stmt FROM @daoapi_sync_ddl;
EXECUTE daoapi_sync_stmt;
DEALLOCATE PREPARE daoapi_sync_stmt;
