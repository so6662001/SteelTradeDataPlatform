-- 通知的发件箱（T-M0-11）：业务代码在自己的业务库事务里往这里插一行，就算把通知事件发布出去了。
-- 事务提交，这一行就在，通知不会丢；事务回滚，这一行也没了，通知不会发出去。
-- 业务后台里的投递器把这里的行取走：找接收人、生成站内信和发送记录，然后删掉这一行。所以这是一张队列表，平时接近空的，不是大表。
-- 上游查询服务、下游业务服务、数据处理服务的账号对这张表只有插入权限（deploy/init/tidb/90-table-grants.sql），读、改、删都不行。
CREATE TABLE notify_outbox (
    outbox_id       BIGINT        NOT NULL COMMENT '雪花标识，发布方生成',
    enterprise_id   BIGINT        NOT NULL COMMENT '接收企业；给平台人员的事件记 0',
    event_code      VARCHAR(64)   NOT NULL COMMENT '通知事件编码',
    occurred_on     DATE          NOT NULL COMMENT '事情发生的日期。同一家企业、同一天、同一个事件、同一个幂等键只发一次',
    dedup_key       VARCHAR(64)   NOT NULL COMMENT '发布方给的幂等键',
    payload         VARCHAR(4000) NOT NULL COMMENT '变量和发布方指定的接收人，JSON。未注册联系人的手机号全文只在这里和发送队列里，处理完就删',
    source_app      VARCHAR(32)   NOT NULL COMMENT '哪个应用发布的',
    state           VARCHAR(8)    NOT NULL COMMENT 'PENDING 待处理；DEAD 反复处理不了，停下来等人看',
    attempts        INT           NOT NULL COMMENT '处理过几次',
    next_attempt_at DATETIME(3)   NOT NULL COMMENT '下一次处理的时间',
    last_error      VARCHAR(200)  NOT NULL COMMENT '最近一次处理失败的原因，只有异常的类名和错误码，不带内容',
    created_at      DATETIME(3)   NOT NULL COMMENT '发布时间',
    PRIMARY KEY (outbox_id) CLUSTERED,
    KEY idx_due (state, next_attempt_at, outbox_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '通知的发件箱（队列）';
