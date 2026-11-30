-- 下游企业的限流配额（T-M1-12，OP-03“限流配额调整”，PRD 08 第 7.5 节“限流：可按企业调整”）：运营给某一家企业单独定的取值，一家企业一行。
-- 只有被运营调整过的企业才有行；没有行、或者某一列为空，就是跟随平台默认值（参数中心的 ingest.rateLimitPerSecond 乘 60、ingest.batchMaxRows）。
-- 单独一张窄表：开放接入网关受理上传时要读它（按企业标识的主键点查），表里只有两个数和版本号，
-- 没有企业名称、没有调整原因、没有是谁调整的（表级授权见 deploy/init/tidb/90-table-grants.sql）；谁、什么时候、为什么调整的在审计里。
-- 调整是带条件的更新（WHERE enterprise_id = ? AND quota_version = 原版本号），两个人同时调整只有一个成功。
-- 不是大表：最多一家下游企业一行，不分区。
CREATE TABLE enterprise_ingest_quota (
    enterprise_id   BIGINT      NOT NULL COMMENT '企业标识',
    rate_per_minute INT         NULL     COMMENT '每分钟调用上限（次）；为空是跟随平台默认值',
    batch_max_rows  INT         NULL     COMMENT '单批最大行数；为空是跟随平台默认值',
    quota_version   BIGINT      NOT NULL COMMENT '版本号，从 1 起，每调整一次加 1。读的一方按它判断缓存是不是旧的',
    created_at      DATETIME(3) NOT NULL COMMENT '第一次调整的时间',
    updated_at      DATETIME(3) NOT NULL COMMENT '最近一次调整的时间',
    PRIMARY KEY (enterprise_id) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '下游企业的限流配额';
