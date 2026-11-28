-- 环境验证用，不是业务表。验证完由脚本删除。
-- 写法照 docs/dev/architecture.md 第 3.3 节：聚簇主键以企业标识开头，按业务日期做月分区，主键包含分区列。
CREATE TABLE _env_verify_partitioned (
    enterprise_id BIGINT        NOT NULL,
    biz_date      DATE          NOT NULL,
    row_id        BIGINT        NOT NULL,
    qty           DECIMAL(18,3) NOT NULL,
    PRIMARY KEY (enterprise_id, biz_date, row_id) CLUSTERED
)
PARTITION BY RANGE COLUMNS (biz_date) (
    PARTITION p202611 VALUES LESS THAN ('2026-12-01'),
    PARTITION p202612 VALUES LESS THAN ('2027-01-01')
);

-- 按企业标识的范围预先切分
SPLIT PARTITION TABLE _env_verify_partitioned BETWEEN (0, '2026-01-01', 0) AND (1000000, '2026-01-01', 0) REGIONS 4;

INSERT INTO _env_verify_partitioned VALUES (1, '2026-11-28', 1, 1.5), (2, '2026-12-01', 1, 2.5);
