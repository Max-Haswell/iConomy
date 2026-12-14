CREATE TABLE IF NOT EXISTS %1s (
    id VARCHAR(36) PRIMARY KEY,
    event_time BIGINT NOT NULL,
    where_name VARCHAR(64),
    from_name VARCHAR(64),
    to_name VARCHAR(64),
    from_balance DECIMAL(64, 2),
    to_balance DECIMAL(64, 2),
    gain DECIMAL(64, 2),
    loss DECIMAL(64, 2),
    set_balance DECIMAL(64, 2)
);
