-- 可见范围变更单（T-M1-09，PRD 04 的 SM-02，PRD 05 的 SCOPE_CHANGE，UP-117、OP-26）：厂家增加、减少资格大类的变更单。
-- 可见范围本身不存表（等于购买主体各成员企业现在有效的资格大类的并集，每次现算）；这里存的是“谁要改、改什么、哪天生效、办到哪一步”。
-- 状态只通过带条件的更新改变（WHERE status = 原状态 AND status_version = 原版本号），并发时只有一个成功。
-- 增加的变更单带一份“资格变更”的资格申请（application_id），资格审核在那份申请上做；减少的没有。
-- 涉及的大类另存在 scope_change_category 里，操作记录在 scope_change_record 里。
-- 不是大表：一家厂家一年也就几张。按主键点查；运营按状态看列表走 idx_sc_status_id，不分状态走主键；
-- 一家企业自己的变更单、发起时查有没有没办完的走 idx_sc_enterprise；调度任务取到了生效日的、监控取近期已执行的走 idx_sc_status_effective。
CREATE TABLE scope_change (
    change_id         BIGINT       NOT NULL COMMENT '变更单标识，雪花',
    change_no         VARCHAR(32)  NOT NULL COMMENT '变更单编号，给人看的：SC-发起日期-变更单标识的后六位',
    buyer_id          BIGINT       NOT NULL COMMENT '发起时这家企业所在的购买主体',
    buyer_name        VARCHAR(200) NOT NULL COMMENT '发起时购买主体的名称',
    enterprise_id     BIGINT       NOT NULL COMMENT '资格登记在哪家企业名下（被变更可见范围的厂家）',
    enterprise_name   VARCHAR(200) NOT NULL COMMENT '发起时这家企业的名称',
    qualification_id  BIGINT       NOT NULL COMMENT '这家企业的厂家资格',
    change_type       VARCHAR(16)  NOT NULL COMMENT '类型：ADD 增加资格大类，REDUCE 减少资格大类',
    origin            VARCHAR(16)  NOT NULL COMMENT '谁发起的：MILL 厂家的企业管理员，OPERATOR 平台运营',
    status            VARCHAR(24)  NOT NULL COMMENT '状态：PENDING_QUALIFICATION 待资格审核，PENDING_REVIEW 待复核，PENDING_EFFECTIVE 待生效，EXECUTED 已执行，REJECTED 已驳回，WITHDRAWN 已撤回',
    status_version    BIGINT       NOT NULL COMMENT '状态版本号，从 1 起，每改一次加 1',
    reason            VARCHAR(500) NULL     COMMENT '发起时写的原因；运营发起的必填',
    effective_date    DATE         NULL     COMMENT '生效日。发起时可以先填，复核通过时定下来；还没有定为空',
    impact_available  TINYINT      NOT NULL COMMENT '发起时受影响的内容有没有来源：1 有（数字在 scope_change_category 里），0 没有。增加的是 0',
    application_id    BIGINT       NULL     COMMENT '增加的变更单：对应的“资格变更”资格申请；减少的为空',
    application_no    VARCHAR(32)  NULL     COMMENT '那份申请的编号',
    submitted_by      BIGINT       NOT NULL COMMENT '发起人的用户标识',
    submitted_by_name VARCHAR(64)  NOT NULL COMMENT '发起人的姓名',
    submitted_at      DATETIME(3)  NOT NULL COMMENT '发起的时间',
    reviewer_id       BIGINT       NULL     COMMENT '复核人的用户标识；还没有复核为空',
    reviewer_name     VARCHAR(64)  NULL     COMMENT '复核人的姓名',
    reviewed_at       DATETIME(3)  NULL     COMMENT '复核的时间',
    review_note       VARCHAR(500) NULL     COMMENT '复核驳回的原因、通过时的说明；资格审核不通过时是审核的依据',
    executed_at       DATETIME(3)  NULL     COMMENT '到生效日执行的时间；还没有执行为空',
    created_at        DATETIME(3)  NOT NULL COMMENT '建立时间',
    updated_at        DATETIME(3)  NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (change_id) CLUSTERED,
    UNIQUE KEY uk_sc_application (application_id),
    KEY idx_sc_status_id (status, change_id),
    KEY idx_sc_enterprise (enterprise_id, change_id),
    KEY idx_sc_status_effective (status, effective_date, change_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '可见范围变更单';
