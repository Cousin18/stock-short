CREATE TABLE dataset_bar (
    dataset_batch_id BIGINT NOT NULL,
    market_daily_bar_id BIGINT NOT NULL,
    PRIMARY KEY (dataset_batch_id, market_daily_bar_id),
    KEY idx_dataset_bar_lookup (market_daily_bar_id, dataset_batch_id),
    CONSTRAINT fk_dataset_bar_batch FOREIGN KEY (dataset_batch_id) REFERENCES dataset_batch(id),
    CONSTRAINT fk_dataset_bar_bar FOREIGN KEY (market_daily_bar_id) REFERENCES market_daily_bar(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE dataset_batch ADD COLUMN published_at DATETIME(6) NULL;

UPDATE dataset_batch SET published_at = created_at WHERE status = 'PUBLISHED';

INSERT IGNORE INTO dataset_bar(dataset_batch_id, market_daily_bar_id)
SELECT d.id, b.id
FROM dataset_batch d
JOIN market_daily_bar b ON b.dataset_version = d.dataset_version
WHERE d.status = 'PUBLISHED';
