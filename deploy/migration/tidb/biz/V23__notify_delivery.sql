-- 通知的发送记录（T-M0-11）：一个事件发给一个接收人的一个通道一行，记着现在的状态和发了几次。
-- 不存发出去的内容：站内信的内容在 notify_inbox；外部通道发的是“通道一侧的模板编码加变量”，变量在 notify_event。
-- 未注册联系人的手机号这里只有脱敏以后的样子，全文只在发送队列里，发完就删。
CREATE TABLE notify_delivery (
    enterprise_id    BIGINT       NOT NULL COMMENT '接收企业；给平台人员的事件记 0',
    event_date       DATE         NOT NULL COMMENT '事件的发生日期，分区列',
    delivery_id      BIGINT       NOT NULL COMMENT '雪花标识',
    event_id         BIGINT       NOT NULL COMMENT '哪个通知事件',
    event_code       VARCHAR(64)  NOT NULL COMMENT '通知事件编码',
    channel          VARCHAR(16)  NOT NULL COMMENT '通道：IN_APP、SMS、EMAIL、WECHAT',
    recipient_type   VARCHAR(16)  NOT NULL COMMENT 'USER 已注册的用户；EXTERNAL_MOBILE 未注册的联系人',
    user_id          BIGINT       NOT NULL COMMENT '接收人的用户标识；未注册的联系人记 0',
    portal_side      VARCHAR(16)  NOT NULL COMMENT '发给这个人的哪一端：UPSTREAM、DOWNSTREAM、PLATFORM；未注册的联系人为空',
    recipient_masked VARCHAR(32)  NOT NULL COMMENT '未注册联系人脱敏以后的手机号；已注册的用户为空',
    status           VARCHAR(16)  NOT NULL COMMENT 'PENDING 待发送（含等着重试）；ACCEPTED 通道已受理，等回执；DELIVERED 已送达；FAILED 发送失败',
    attempts         INT          NOT NULL COMMENT '调了几次通道；站内信记 1',
    failure_code     VARCHAR(48)  NOT NULL COMMENT '失败的原因编码；没有失败为空',
    port_delivery_id VARCHAR(64)  NOT NULL COMMENT '通道一侧给的发送记录标识；没有为空',
    created_at       DATETIME(3)  NOT NULL COMMENT '生成时间',
    updated_at       DATETIME(3)  NOT NULL COMMENT '状态最后一次变化的时间',
    completed_at     DATETIME(3)  NULL COMMENT '送达或失败的时间；还没有结果为空',
    PRIMARY KEY (enterprise_id, event_date, delivery_id) CLUSTERED,
    KEY idx_event (enterprise_id, event_date, event_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '通知的发送记录'
PARTITION BY RANGE COLUMNS (event_date) (
    PARTITION p202611 VALUES LESS THAN ('2026-12-01')
);
