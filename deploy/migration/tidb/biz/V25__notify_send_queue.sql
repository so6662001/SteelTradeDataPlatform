-- 外部通道的发送队列（T-M0-11）：等着发送、等着重试、等着回执的发送记录各有一行，有了结果就删掉。
-- 发送记录在按企业和日期组织的大表里，不能跨企业去扫“哪些还没发”，所以待办另放在这张小表里，
-- 投递器扫这里，再带着企业标识和日期去大表里按主键改状态。平时接近空的，不是大表。
-- 多个实例不重复发：取走一行就是把 next_attempt_at 从读到的值改成租约到期的时刻，只有一个实例改得成。
CREATE TABLE notify_send_queue (
    delivery_id      BIGINT        NOT NULL COMMENT '哪一条发送记录',
    enterprise_id    BIGINT        NOT NULL COMMENT '发送记录所在的企业',
    event_date       DATE          NOT NULL COMMENT '发送记录所在的日期',
    channel          VARCHAR(16)   NOT NULL COMMENT '通道：SMS、EMAIL、WECHAT',
    phase            VARCHAR(8)    NOT NULL COMMENT 'SEND 等着发送；RECEIPT 通道已受理，等回执',
    round_no         INT           NOT NULL COMMENT '第几轮。通道明确说失败以后换一轮，幂等键跟着换；调用出错的重试不换',
    attempts         INT           NOT NULL COMMENT '已经调了几次通道',
    payload          VARCHAR(4000) NOT NULL COMMENT '调通道要用的内容，JSON：接收人、通道一侧的模板编码、模板参数',
    port_delivery_id VARCHAR(64)   NOT NULL COMMENT '通道一侧给的发送记录标识；还没有受理为空',
    accepted_at      DATETIME(3)   NULL COMMENT '通道受理的时间，用来判断等回执等了多久',
    next_attempt_at  DATETIME(3)   NOT NULL COMMENT '下一次处理的时间；被一个实例取走时是租约到期的时刻',
    created_at       DATETIME(3)   NOT NULL COMMENT '进队列的时间',
    PRIMARY KEY (delivery_id) CLUSTERED,
    KEY idx_due (next_attempt_at, delivery_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '外部通道的发送队列';
