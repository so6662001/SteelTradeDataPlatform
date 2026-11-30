-- 主数据变更单（T-M1-05 主数据变更流程）。一行是一张变更单：一组对主数据的操作，一起评估、一起复核、到生效日一起生效。
-- 状态和转换照 PRD 04 的 SM-25：DRAFT 草稿，ASSESSING 影响评估，IN_REVIEW 待复核，PENDING_EFFECTIVE 待生效，
-- EFFECTIVE 已生效，REJECTED 已驳回，WITHDRAWN 已撤回。放弃的草稿直接删掉这一行。
-- 状态只用带条件的更新来改（WHERE status = 原状态）；复核的更新里还带着“复核人不是提交人”。
-- ops 是这张单的操作清单（JSON），impact 是提交时存下来的影响评估（JSON，含受影响的厂家名单）；
-- 都是平台自己的主数据和厂家的名称、资格大类，不含任何一家企业的经营数据。
-- 小表：一年几千行，不分区，主键是雪花标识。只有业务后台读写（sdp_biz 的库级权限），不授权给别的应用账号。
CREATE TABLE master_change (
    change_id           BIGINT        NOT NULL COMMENT '变更标识（雪花）',
    change_no           VARCHAR(32)   NOT NULL COMMENT '变更单号，给人看的：MDC-日期-当日序号，例如 MDC-20261124-002',
    object_type         VARCHAR(32)   NOT NULL COMMENT '变更的对象类型：第一个操作的对象类型，例如 CATEGORY、BAND',
    category_code       VARCHAR(32)       NULL COMMENT '所属大类的编码；不属于某一个大类的为空',
    target              VARCHAR(128)  NOT NULL COMMENT '变更的对象，给人看的写法，例如 焊管 · 壁厚分段',
    content             VARCHAR(512)  NOT NULL COMMENT '变更内容的摘要',
    ops                 MEDIUMTEXT    NOT NULL COMMENT '操作清单（JSON 数组）',
    op_count            INT           NOT NULL COMMENT '操作的个数',
    permission_change   TINYINT       NOT NULL COMMENT '是不是大类变更（按权限变更管理，MD-32）：1 是，0 否',
    status              VARCHAR(20)   NOT NULL COMMENT '状态，见表头',
    revision            INT           NOT NULL COMMENT '内容的修订号：草稿每改一次加一，评估和提交时要对得上',
    impact              MEDIUMTEXT        NULL COMMENT '影响评估（JSON）；提交以后不再变',
    assessed_at         DATETIME(3)       NULL COMMENT '最近一次生成影响评估的时间',
    reason              VARCHAR(512)      NULL COMMENT '变更原因；提交时必有',
    effective_date      DATE              NULL COMMENT '生效日期；提交时必有',
    recalc_requested    TINYINT       NOT NULL COMMENT '是否申请按新方案重算历史数据：1 是，0 否',
    impact_acked        TINYINT       NOT NULL COMMENT '提交人是否确认已核对权限影响评估：1 是，0 否',
    notice_days         INT               NULL COMMENT '提交时的公示期天数；不是大类变更的为空',
    submitter_id        BIGINT        NOT NULL COMMENT '起草人（也是提交人）的用户标识',
    submitter_name      VARCHAR(64)   NOT NULL COMMENT '起草人的姓名',
    submitted_at        DATETIME(3)       NULL COMMENT '最近一次提交的时间',
    reviewer_id         BIGINT            NULL COMMENT '复核人的用户标识',
    reviewer_name       VARCHAR(64)       NULL COMMENT '复核人的姓名',
    reviewed_at         DATETIME(3)       NULL COMMENT '复核时间',
    review_comment      VARCHAR(512)      NULL COMMENT '复核意见；驳回时必有',
    withdrawn_at        DATETIME(3)       NULL COMMENT '最近一次撤回的时间',
    activated_at        DATETIME(3)       NULL COMMENT '实际生效的时刻',
    notice_pending      TINYINT       NOT NULL COMMENT '还没发出去的通知，两项相加：1 复核通过后的，2 生效后的；0 是没有',
    apply_attempts      INT           NOT NULL COMMENT '到期生效试过几次没成',
    apply_error         VARCHAR(512)      NULL COMMENT '最近一次生效没成的原因',
    next_attempt_at     DATETIME(3)       NULL COMMENT '生效没成以后，最早什么时候再试',
    created_at          DATETIME(3)   NOT NULL COMMENT '这一行的写入时间',
    updated_at          DATETIME(3)   NOT NULL COMMENT '这一行最后一次更新的时间',
    PRIMARY KEY (change_id) CLUSTERED,
    UNIQUE KEY uk_master_change_no (change_no),
    KEY idx_master_change_status (status, change_id),
    KEY idx_master_change_notice (notice_pending, change_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '主数据变更单（SM-25）';
