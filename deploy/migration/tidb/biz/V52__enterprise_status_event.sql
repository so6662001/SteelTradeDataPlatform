-- 下游企业板块状态的变更事件（T-M1-07）：状态每变一次写一行，和状态的更新在同一个事务里。
-- 两个用途：一是状态变更的历史；二是事件的发件箱，状态改了事件一定在这里，状态没改成这里就没有。
-- 事务提交以后由进程内的分发器按 (企业, 版本号) 的顺序交给订阅方，全部订阅方处理完才标成已发出；
-- 没发出去的（进程停了、订阅方报错）由定时补发接着发，所以订阅方会收到至少一次。
-- 主键以企业标识开头：一家企业的历史是一段连续的范围。事件标识另有唯一键，给订阅方去重用。
-- 找待发出的事件走 (dispatch_state, enterprise_id, status_version) 索引，已发出的不在这一段里。
CREATE TABLE enterprise_status_event (
    enterprise_id       BIGINT       NOT NULL COMMENT '企业标识',
    status_version      BIGINT       NOT NULL COMMENT '这次变化以后的状态版本号',
    event_id            BIGINT       NOT NULL COMMENT '事件标识，雪花',
    transition          VARCHAR(24)  NOT NULL COMMENT '发生的转换：ADMIT 准入通过，FIRST_VALID_REPORT 首次有效报送，PAUSE 暂停，RESUME 恢复，REQUEST_EXIT 申请退出，WITHDRAW_EXIT 冷静期内撤回，COMPLETE_EXIT 冷静期结束，READMIT 重新入驻',
    from_status         VARCHAR(16)  NULL     COMMENT '变化前的状态；第一次进入板块时为空',
    to_status           VARCHAR(16)  NOT NULL COMMENT '变化后的状态',
    actor_type          VARCHAR(16)  NOT NULL COMMENT '触发方：ENTERPRISE 企业管理员，OPERATOR 运营，SYSTEM 系统任务',
    actor_user_id       BIGINT       NULL     COMMENT '触发人的用户标识；系统任务为空',
    reason              VARCHAR(512) NULL     COMMENT '依据：运营暂停、恢复时必填',
    paused_by           VARCHAR(16)  NULL     COMMENT '变化后是谁暂停的，同状态表',
    cooling_off_ends_at DATETIME(3)  NULL     COMMENT '变化后冷静期结束的时间，同状态表',
    occurred_at         DATETIME(3)  NOT NULL COMMENT '状态变化的时间',
    dispatch_state      TINYINT      NOT NULL COMMENT '0 待发出，1 已发出',
    dispatch_attempts   INT          NOT NULL COMMENT '已经尝试发出几次',
    claimed_until       DATETIME(3)  NULL     COMMENT '正在发出的一方占用到什么时候；过了这个时间别的实例可以接手',
    dispatched_at       DATETIME(3)  NULL     COMMENT '全部订阅方处理完的时间',
    PRIMARY KEY (enterprise_id, status_version) CLUSTERED,
    UNIQUE KEY uk_ese_event_id (event_id),
    KEY idx_ese_dispatch (dispatch_state, enterprise_id, status_version)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '下游企业板块状态的变更事件';
