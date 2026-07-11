CREATE TABLE security (
    id BIGINT PRIMARY KEY,
    symbol VARCHAR(16) NOT NULL,
    name VARCHAR(64) NOT NULL,
    market VARCHAR(8) NOT NULL,
    board VARCHAR(16) NOT NULL,
    risk_warning BOOLEAN NOT NULL DEFAULT FALSE,
    listed BOOLEAN NOT NULL DEFAULT TRUE,
    listed_on DATE NOT NULL,
    UNIQUE KEY uk_security_market_symbol (market, symbol),
    KEY idx_security_scope (board, market, listed, risk_warning)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE security_source_mapping (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    security_id BIGINT NOT NULL,
    source_code VARCHAR(32) NOT NULL,
    source_symbol VARCHAR(32) NOT NULL,
    UNIQUE KEY uk_source_symbol (source_code, source_symbol),
    CONSTRAINT fk_mapping_security FOREIGN KEY (security_id) REFERENCES security(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE trading_calendar (
    market VARCHAR(8) NOT NULL,
    trade_date DATE NOT NULL,
    trading_day BOOLEAN NOT NULL,
    PRIMARY KEY (market, trade_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE security_status_daily (
    security_id BIGINT NOT NULL,
    trade_date DATE NOT NULL,
    suspended BOOLEAN NOT NULL DEFAULT FALSE,
    risk_warning BOOLEAN NOT NULL DEFAULT FALSE,
    limit_up BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (security_id, trade_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE market_daily_bar (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    security_id BIGINT NOT NULL,
    trade_date DATE NOT NULL,
    open_price DECIMAL(18,4) NOT NULL,
    high_price DECIMAL(18,4) NOT NULL,
    low_price DECIMAL(18,4) NOT NULL,
    close_price DECIMAL(18,4) NOT NULL,
    volume BIGINT NOT NULL,
    amount DECIMAL(22,2) NOT NULL,
    source_code VARCHAR(32) NOT NULL,
    revision INT NOT NULL,
    dataset_version VARCHAR(64),
    quality_status VARCHAR(16) NOT NULL DEFAULT 'VALID',
    UNIQUE KEY uk_daily_bar (security_id, trade_date, source_code, revision),
    KEY idx_daily_bar_lookup (security_id, trade_date, dataset_version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE corporate_action (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    security_id BIGINT NOT NULL,
    ex_date DATE NOT NULL,
    action_type VARCHAR(24) NOT NULL,
    value DECIMAL(20,8) NOT NULL,
    source_code VARCHAR(32) NOT NULL,
    revision INT NOT NULL DEFAULT 1,
    UNIQUE KEY uk_corporate_action (security_id, ex_date, action_type, source_code, revision)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE adjustment_factor (
    security_id BIGINT NOT NULL,
    trade_date DATE NOT NULL,
    version VARCHAR(64) NOT NULL,
    factor DECIMAL(24,12) NOT NULL,
    PRIMARY KEY (security_id, trade_date, version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE crawler_job (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    idempotency_key VARCHAR(160) NOT NULL,
    source_code VARCHAR(32) NOT NULL,
    data_type VARCHAR(32) NOT NULL,
    trade_date DATE NOT NULL,
    status VARCHAR(24) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    error_message VARCHAR(1000),
    lease_until DATETIME(6),
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_crawler_job (idempotency_key),
    KEY idx_crawler_job_status (status, lease_until)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE raw_object (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    source_code VARCHAR(32) NOT NULL,
    object_path VARCHAR(512) NOT NULL,
    content_hash CHAR(64) NOT NULL,
    adapter_version VARCHAR(32) NOT NULL,
    batch_version VARCHAR(64) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_raw_object_hash (source_code, content_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE dataset_batch (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    dataset_version VARCHAR(64) NOT NULL,
    trade_date DATE NOT NULL,
    status VARCHAR(24) NOT NULL,
    expected_count INT NOT NULL,
    actual_count INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_dataset_version (dataset_version),
    KEY idx_dataset_published (trade_date, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE data_quality_issue (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    dataset_version VARCHAR(64) NOT NULL,
    security_id BIGINT,
    rule_code VARCHAR(64) NOT NULL,
    severity VARCHAR(16) NOT NULL,
    message VARCHAR(1000) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    KEY idx_quality_batch (dataset_version, severity)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE analysis_run (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    trade_date DATE NOT NULL,
    dataset_version VARCHAR(64) NOT NULL,
    strategy_version VARCHAR(64) NOT NULL,
    config_hash CHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_analysis_run (trade_date, strategy_version, dataset_version, config_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE factor_snapshot (
    analysis_run_id BIGINT NOT NULL,
    security_id BIGINT NOT NULL,
    factor_code VARCHAR(64) NOT NULL,
    factor_value DECIMAL(20,8) NOT NULL,
    PRIMARY KEY (analysis_run_id, security_id, factor_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE screening_result (
    analysis_run_id BIGINT NOT NULL,
    security_id BIGINT NOT NULL,
    symbol VARCHAR(16) NOT NULL,
    name VARCHAR(64) NOT NULL,
    score DECIMAL(10,4) NOT NULL,
    rank_no INT NOT NULL,
    factors_json JSON NOT NULL,
    reasons VARCHAR(1000) NOT NULL,
    UNIQUE KEY uk_screening_result (analysis_run_id, security_id),
    KEY idx_screening_rank (analysis_run_id, rank_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE backtest_run (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    strategy_version VARCHAR(64) NOT NULL,
    dataset_version VARCHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL,
    parameters_json JSON NOT NULL,
    created_at DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE backtest_metric (
    backtest_run_id BIGINT NOT NULL,
    metric_code VARCHAR(64) NOT NULL,
    metric_value DECIMAL(20,8) NOT NULL,
    PRIMARY KEY (backtest_run_id, metric_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
