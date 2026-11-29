-- 站内信（T-M0-11）：一个人在一个端里收到的一条消息一行。平台人员没有所属企业，企业标识记 0。
-- 同时有上游和下游身份的人，两个端的消息分开：在哪个端就只看得到发给那个端的。
-- 内容是发的时候按模板写好的，不带数量、价格、金额（变量在发布时检查过）。
CREATE TABLE notify_inbox (
    enterprise_id BIGINT        NOT NULL COMMENT '接收人所属的企业；平台人员记 0',
    msg_date      DATE          NOT NULL COMMENT '站内信生成的日期，分区列',
    message_id    BIGINT        NOT NULL COMMENT '雪花标识',
    user_id       BIGINT        NOT NULL COMMENT '接收人的用户标识',
    portal_side   VARCHAR(16)   NOT NULL COMMENT '发给哪一端：UPSTREAM、DOWNSTREAM、PLATFORM',
    event_code    VARCHAR(64)   NOT NULL COMMENT '通知事件编码',
    event_id      BIGINT        NOT NULL COMMENT '哪个通知事件',
    level         VARCHAR(8)    NOT NULL COMMENT '提醒的程度：INFO、WARN、ERROR',
    title         VARCHAR(120)  NOT NULL COMMENT '标题',
    body          VARCHAR(1000) NOT NULL COMMENT '正文',
    link_page     VARCHAR(16)   NOT NULL COMMENT '去哪个页面处理，PRD 07 的页面编号；没有为空',
    read_flag     TINYINT       NOT NULL COMMENT '0 未读，1 已读',
    read_at       DATETIME(3)   NULL COMMENT '标成已读的时间',
    created_at    DATETIME(3)   NOT NULL COMMENT '生成时间',
    PRIMARY KEY (enterprise_id, msg_date, message_id) CLUSTERED,
    KEY idx_user (enterprise_id, user_id, portal_side, msg_date, message_id),
    KEY idx_unread (enterprise_id, user_id, portal_side, read_flag, msg_date, message_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '站内信'
PARTITION BY RANGE COLUMNS (msg_date) (
    PARTITION p202611 VALUES LESS THAN ('2026-12-01')
);
