-- 在现有 DaoApi 数据库执行。只增加表和列，可以重复执行。
SET @daoapi_budget_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.columns
            WHERE table_schema = DATABASE() AND table_name = 'api_keys' AND column_name = 'budget_limit_usd'),
    'DO 0',
    'ALTER TABLE api_keys ADD COLUMN budget_limit_usd DECIMAL(30,12) NOT NULL DEFAULT 0'
);
PREPARE daoapi_budget_stmt FROM @daoapi_budget_ddl;
EXECUTE daoapi_budget_stmt;
DEALLOCATE PREPARE daoapi_budget_stmt;

SET @daoapi_budget_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.columns
            WHERE table_schema = DATABASE() AND table_name = 'api_keys' AND column_name = 'spent_usd'),
    'DO 0',
    'ALTER TABLE api_keys ADD COLUMN spent_usd DECIMAL(30,12) NOT NULL DEFAULT 0'
);
PREPARE daoapi_budget_stmt FROM @daoapi_budget_ddl;
EXECUTE daoapi_budget_stmt;
DEALLOCATE PREPARE daoapi_budget_stmt;

CREATE TABLE IF NOT EXISTS model_prices (
    model VARCHAR(255) NOT NULL PRIMARY KEY,
    input_usd_per_million DECIMAL(18,6) NOT NULL,
    output_usd_per_million DECIMAL(18,6) NOT NULL,
    max_input_tokens INT NOT NULL,
    max_output_tokens INT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
