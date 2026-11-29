-- 已经处理过的通知事件（T-M0-11）：一个事件一行，也是“同一件事不发两遍”的依据。
-- 唯一键必须包含分区列，所以去重的范围是：同一家企业、同一个发生日期、同一个事件、同一个幂等键。
-- 变量在发布时已经过内容检查（没有数量、价格、金额），照原样留着，查问题时知道当时发的是什么。
CREATE TABLE notify_event (
    enterprise_id   BIGINT        NOT NULL COMMENT '接收企业；给平台人员的事件记 0',
    event_date      DATE          NOT NULL COMMENT '事情发生的日期（发布方给的），分区列',
    event_id        BIGINT        NOT NULL COMMENT '雪花标识',
    event_code      VARCHAR(64)   NOT NULL COMMENT '通知事件编码',
    dedup_key       VARCHAR(64)   NOT NULL COMMENT '发布方给的幂等键',
    variables       VARCHAR(2000) NOT NULL COMMENT '变量，JSON',
    outcome         VARCHAR(16)   NOT NULL COMMENT 'DISPATCHED 已经生成发送记录；NO_RECIPIENT 没有找到接收人',
    recipient_count INT           NOT NULL COMMENT '找到几个接收人',
    source_app      VARCHAR(32)   NOT NULL COMMENT '哪个应用发布的',
    published_at    DATETIME(3)   NOT NULL COMMENT '发布方写进发件箱的时间',
    created_at      DATETIME(3)   NOT NULL COMMENT '投递器处理的时间',
    PRIMARY KEY (enterprise_id, event_date, event_id) CLUSTERED,
    UNIQUE KEY uk_dedup (enterprise_id, event_date, event_code, dedup_key)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '通知事件'
PARTITION BY RANGE COLUMNS (event_date) (
    PARTITION p202611 VALUES LESS THAN ('2026-12-01')
);
