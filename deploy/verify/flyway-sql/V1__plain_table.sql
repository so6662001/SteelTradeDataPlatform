-- 环境验证用，不是业务表。验证完由脚本删除。
CREATE TABLE _env_verify_plain (
    id         BIGINT       NOT NULL AUTO_RANDOM,
    name       VARCHAR(64)  NOT NULL,
    created_at DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id) CLUSTERED,
    UNIQUE KEY uk_name (name)
);

INSERT INTO _env_verify_plain (name) VALUES ('a'), ('b');
