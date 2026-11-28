-- 环境验证用，不是业务表。验证完由脚本删除。
ALTER TABLE _env_verify_partitioned ADD PARTITION (PARTITION p202701 VALUES LESS THAN ('2027-02-01'));
ALTER TABLE _env_verify_plain ADD COLUMN remark VARCHAR(100) NULL, ADD INDEX idx_created_at (created_at);
