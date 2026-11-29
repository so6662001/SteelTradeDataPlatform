-- 平台参数（键值型）此刻生效的取值（T-M0-12 参数中心与双人复核）。一个参数一行，只有生效过变更的参数才有行；
-- 没有行的参数取代码里登记的默认值。读参数的一方只读这张表，所以读不到待复核、待生效的内容。
-- 只在变更生效的那个事务里写（业务后台，sdp_biz 的库级权限）；
-- 开放网关、数据处理、上游查询服务、下游业务服务只有查询权限（deploy/init/tidb/90-table-grants.sql），聚合服务对业务库本来就是只读。
-- 小表：几十行，不分区。
CREATE TABLE param_effective (
    param_type      VARCHAR(32)   NOT NULL COMMENT '变更类型编码，这张表里是 PLATFORM_PARAM',
    object_key      VARCHAR(64)   NOT NULL COMMENT '参数编码',
    version_no      INT           NOT NULL COMMENT '此刻生效的版本号，从 1 起',
    param_value     TEXT          NOT NULL COMMENT '此刻生效的取值',
    effective_from  DATETIME(3)   NOT NULL COMMENT '从什么时候起生效',
    change_id       BIGINT        NOT NULL COMMENT '对应的变更标识',
    updated_at      DATETIME(3)   NOT NULL COMMENT '这一行最后一次更新的时间',
    PRIMARY KEY (param_type, object_key) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '平台参数此刻生效的取值';
