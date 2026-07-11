ALTER TABLE market_daily_bar
    ADD COLUMN price_mode VARCHAR(24) NOT NULL DEFAULT 'RAW';

ALTER TABLE market_daily_bar
    DROP INDEX uk_daily_bar,
    ADD UNIQUE KEY uk_daily_bar (security_id, trade_date, source_code, revision, price_mode);

ALTER TABLE security_status_daily
    ADD COLUMN delisted BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE adjustment_factor
    ADD COLUMN created_at DATETIME(6) NULL;

UPDATE adjustment_factor SET created_at = '1970-01-01 00:00:00.000000' WHERE created_at IS NULL;

ALTER TABLE adjustment_factor MODIFY created_at DATETIME(6) NOT NULL;
