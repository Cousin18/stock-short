ALTER TABLE market_daily_bar
    ADD COLUMN turnover_rate DECIMAL(12,6) NULL COMMENT '换手率百分数',
    ADD COLUMN total_market_cap DECIMAL(24,2) NULL COMMENT '总市值元',
    ADD COLUMN circulating_market_cap DECIMAL(24,2) NULL COMMENT '流通市值元';

CREATE INDEX idx_daily_bar_risk_snapshot
    ON market_daily_bar (trade_date, security_id, turnover_rate, circulating_market_cap);
