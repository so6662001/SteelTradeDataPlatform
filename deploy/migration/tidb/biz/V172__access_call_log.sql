-- 开放接口的调用日志（T-M2-01；US-D06 第 4 条，PG-D02“接口调用日志”）。每次调用一行，是大表：
-- 按调用日期分月分区，聚簇主键以企业标识开头。环境排在企业标识后面、日期前面〔开发设计〕：
-- 沙箱和正式环境的日志在主键上就是分开的两段，按环境列日志是一次主键范围扫描，沙箱的调用再多也不拖慢正式环境的列表。
-- 只记调用的技术信息（接口、批次号、条数、结果码、耗时），不记吨位、金额这类业务数值，也不记请求和响应的内容。
-- 两个二级索引：idx_access_call_app 服务“按来源系统（也就是按应用）筛选”和“应用最近一次调用时间”；
-- idx_access_call_result 服务“只看失败的”（失败的很少，没有它要翻过大量成功的行才凑够一页）。
-- 建表时把当月和往后三个月的分区一起建好（partitions.conf 登记的是提前三个月），以后的月份由 deploy/migrate.sh partitions 维护。
CREATE TABLE access_call_log (
    enterprise_id  BIGINT       NOT NULL COMMENT '调用方企业',
    env            VARCHAR(16)  NOT NULL COMMENT '环境：PROD、SANDBOX',
    call_date      DATE         NOT NULL COMMENT '调用日期（东八区），分区列',
    call_id        BIGINT       NOT NULL COMMENT '调用标识（雪花），受理时生成',
    app_id         BIGINT       NOT NULL COMMENT '哪个应用调的',
    source_system  VARCHAR(32)  NOT NULL COMMENT '来源系统编码（调用时应用上的）',
    called_at      DATETIME(3)  NOT NULL COMMENT '调用时间',
    api            VARCHAR(64)  NOT NULL COMMENT '接口，例如 POST /sales/batch',
    batch_no       VARCHAR(64)  NULL COMMENT '批次号；没有批次的调用为空',
    row_count      INT          NULL COMMENT '这次调用带了多少条；没有的为空',
    http_status    INT          NOT NULL COMMENT 'HTTP 状态',
    result_code    INT          NOT NULL COMMENT '返回的错误码，成功是 0',
    result_message VARCHAR(128) NOT NULL DEFAULT '' COMMENT '返回的提示（错误码的固定文案），不带业务数值',
    success        TINYINT      NOT NULL COMMENT '成功没有：1 成功、0 失败',
    hint_codes     VARCHAR(128) NOT NULL DEFAULT '' COMMENT '提示码，逗号隔开，例如 PRICE_DROPPED',
    duration_ms    INT          NOT NULL COMMENT '耗时，毫秒',
    request_id     VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '请求追踪号',
    created_at     DATETIME(3)  NOT NULL COMMENT '写入时间',
    PRIMARY KEY (enterprise_id, env, call_date, call_id) CLUSTERED,
    KEY idx_access_call_app (enterprise_id, app_id, call_date, call_id),
    KEY idx_access_call_result (enterprise_id, env, success, call_date, call_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '开放接口的调用日志'
PARTITION BY RANGE COLUMNS (call_date) (
    PARTITION p202611 VALUES LESS THAN ('2026-12-01'),
    PARTITION p202612 VALUES LESS THAN ('2027-01-01'),
    PARTITION p202701 VALUES LESS THAN ('2027-02-01'),
    PARTITION p202702 VALUES LESS THAN ('2027-03-01')
);
