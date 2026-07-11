ALTER TABLE analysis_run
    ADD COLUMN config_snapshot JSON NULL,
    ADD COLUMN error_message VARCHAR(1000) NULL,
    ADD COLUMN completed_at DATETIME(6) NULL;

UPDATE analysis_run SET config_snapshot = JSON_OBJECT() WHERE config_snapshot IS NULL;

ALTER TABLE analysis_run MODIFY config_snapshot JSON NOT NULL;
