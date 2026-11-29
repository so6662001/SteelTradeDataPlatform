-- 外部通道每一次发送的记录（T-M0-11）：调一次通道一行，查到回执再追加一行，只追加、不修改。
-- 站内信是本板块自己落库的，写进去就算送达，不在这里记。
CREATE TABLE notify_delivery_attempt (
    enterprise_id   BIGINT      NOT NULL COMMENT '接收企业；给平台人员的事件记 0',
    event_date      DATE        NOT NULL COMMENT '事件的发生日期，分区列',
    attempt_id      BIGINT      NOT NULL COMMENT '雪花标识',
    delivery_id     BIGINT      NOT NULL COMMENT '哪一条发送记录',
    kind            VARCHAR(8)  NOT NULL COMMENT 'SEND 调通道发送；RECEIPT 等回执的结果',
    attempt_no      INT         NOT NULL COMMENT '第几次发送；回执行记的是它对应的那一次',
    idempotency_key VARCHAR(64) NOT NULL COMMENT '这一次交给通道的幂等键',
    outcome         VARCHAR(16) NOT NULL COMMENT 'ACCEPTED 已受理；DELIVERED 已送达；FAILED 通道说失败；ERROR 调用出错；TIMEOUT 等不到回执',
    failure_code    VARCHAR(48) NOT NULL COMMENT '失败的原因编码；没有失败为空',
    will_retry      TINYINT     NOT NULL COMMENT '这一次以后还会不会再发：1 会，0 不会',
    attempted_at    DATETIME(3) NOT NULL COMMENT '这一次的时间',
    PRIMARY KEY (enterprise_id, event_date, attempt_id) CLUSTERED,
    KEY idx_delivery (enterprise_id, event_date, delivery_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '外部通道每一次发送的记录'
PARTITION BY RANGE COLUMNS (event_date) (
    PARTITION p202611 VALUES LESS THAN ('2026-12-01')
);
