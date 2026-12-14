CREATE TABLE IF NOT EXISTS %1s (
    id INT auto_increment PRIMARY KEY,
    username VARCHAR(32) UNIQUE,
    balance DECIMAL (64, 2),
    status INT(2) DEFAULT 0,
    uuid VARCHAR(36)
);
