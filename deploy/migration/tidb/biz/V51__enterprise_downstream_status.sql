-- 下游企业的板块状态（T-M1-07，PRD 04 的 SM-04）：有下游身份的企业才有行，一家企业一行。
-- 单独一张窄表，不和企业档案放在一起：开放接入网关每次受理上传都要看企业状态，它只需要读这一张表，
-- 表里没有企业名称和统一社会信用代码（表级授权见 deploy/init/tidb/90-table-grants.sql）。
-- 状态只通过带条件的更新改变（WHERE status = 原状态 AND status_version = 原版本号），并发时只有一个成功；
-- 每变一次，同一个事务里往 enterprise_status_event 写一行事件。
-- 不是大表。按主键读；按状态筛选和找冷静期到期的企业走 (status, enterprise_id) 索引。
CREATE TABLE enterprise_downstream_status (
    enterprise_id       BIGINT      NOT NULL COMMENT '企业标识',
    status              VARCHAR(16) NOT NULL COMMENT '板块状态：ONBOARDING 入驻中，NORMAL 正常，PAUSED 已暂停，EXITING 退出冷静期，EXITED 已退出',
    status_version      BIGINT      NOT NULL COMMENT '状态版本号，从 1 起，每变一次加 1。读的一方按它判断缓存是不是旧的',
    status_changed_at   DATETIME(3) NOT NULL COMMENT '最近一次状态变化的时间',
    paused_by           VARCHAR(16) NULL     COMMENT '是谁暂停的：ENTERPRISE 企业管理员，OPERATOR 运营。只在已暂停和从已暂停进入的退出冷静期里有值',
    exit_requested_at   DATETIME(3) NULL     COMMENT '申请退出的时间，只在退出冷静期和已退出时有值',
    cooling_off_ends_at DATETIME(3) NULL     COMMENT '冷静期结束的时间，只在退出冷静期和已退出时有值',
    created_at          DATETIME(3) NOT NULL COMMENT '第一次进入板块（准入通过）的时间',
    updated_at          DATETIME(3) NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (enterprise_id) CLUSTERED,
    KEY idx_eds_status (status, enterprise_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '下游企业的板块状态';
