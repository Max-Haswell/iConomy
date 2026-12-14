CREATE TABLE IF NOT EXISTS %1s (id INTEGER PRIMARY KEY, username varchar(32) NOT NULL UNIQUE, balance double(64,2) NOT NULL, status int(2) NOT NULL DEFAULT 0, uuid varchar(36));
