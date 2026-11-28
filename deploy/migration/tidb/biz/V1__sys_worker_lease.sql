-- 雪花标识的机器号租约（T-M0-04）。
-- 每个应用实例启动后在这里占一个机器号，定时续租；实例停掉或失联以后，租约到期，机器号才能被别的实例接手。
-- 这样保证同一时刻没有两个实例用同一个机器号，生成的标识不会重复。
-- 这张表很小（最多 1024 行），不是大表。六个应用都要读写它，表级授权见 deploy/init/tidb/90-table-grants.sql。
CREATE TABLE sys_worker_lease (
    worker_id  INT         NOT NULL COMMENT '机器号，0 到 1023',
    holder     VARCHAR(64) NOT NULL COMMENT '持有者：一次启动生成的随机串',
    app_name   VARCHAR(32) NOT NULL COMMENT '持有者是哪个应用',
    expires_at DATETIME(3) NOT NULL COMMENT '租约到期时间，按数据库的时钟',
    last_ts_ms BIGINT      NOT NULL COMMENT '这个机器号已经用到的时间戳（毫秒）。接手的实例从它之后开始发号',
    updated_at DATETIME(3) NOT NULL COMMENT '最近一次占用或续租的时间',
    PRIMARY KEY (worker_id) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '雪花标识的机器号租约';
