-- 厂家资格申请（T-M1-08，SM-01、SQ-08）：每次申请一份。首次申请（含驳回、撤销以后重新申请）是 FIRST，
-- 到期复核是 RENEWAL。要求补充以后重新提交仍是同一行：submit_seq 加 1，申报的内容按提交序号另存。
-- 首次申请的状态和资格的状态一起变；到期复核的申请有自己的步骤，只有复核通过才改资格（延续有效期）。
-- 状态只通过带条件的更新改变（WHERE status = 原状态 AND status_version = 原版本号）。
-- 不是大表。按主键点查（企业看自己的：从资格那一行的 current_application_id 找过来）；
-- 运营按状态看列表走 idx_qa_status_submitted，不分状态走主键，都是键集分页。
CREATE TABLE qualification_application (
    application_id        BIGINT        NOT NULL COMMENT '申请标识，雪花',
    application_no        VARCHAR(32)   NOT NULL COMMENT '申请编号，给人看的：QA-提交日期-申请标识的后六位',
    qualification_id      BIGINT        NOT NULL COMMENT '所属的厂家资格',
    enterprise_id         BIGINT        NOT NULL COMMENT '申请企业的企业标识',
    enterprise_name       VARCHAR(200)  NOT NULL COMMENT '最近一次提交时企业在货袋子认证的名称',
    type                  VARCHAR(16)   NOT NULL COMMENT '类型：FIRST 首次申请，RENEWAL 到期复核',
    status                VARCHAR(16)   NOT NULL COMMENT '状态：PENDING_FIRST 待初审，SUPPLEMENT 待补充，PENDING_SECOND 待复核，APPROVED 已通过，REJECTED 已驳回',
    status_version        BIGINT        NOT NULL COMMENT '状态版本号，从 1 起，每变一次加 1',
    has_steel             TINYINT       NOT NULL COMMENT '最近一次提交申报的大类里有没有钢材：1 有，0 没有',
    has_non_steel         TINYINT       NOT NULL COMMENT '最近一次提交申报的大类里有没有非钢材：1 有，0 没有',
    submit_seq            INT           NOT NULL COMMENT '第几次提交，从 1 起',
    submitted_by          BIGINT        NOT NULL COMMENT '最近一次提交的人的用户标识（运营发起的到期复核是发起的运营）',
    submitted_by_name     VARCHAR(64)   NOT NULL COMMENT '最近一次提交的人的姓名',
    first_submitted_at    DATETIME(3)   NOT NULL COMMENT '第一次提交的时间',
    submitted_at          DATETIME(3)   NOT NULL COMMENT '最近一次提交的时间',
    affiliates            VARCHAR(2000) NULL     COMMENT '企业申报的集团关联企业名称，换行分开',
    first_reviewer_id     BIGINT        NULL     COMMENT '最近一次初审的人的用户标识',
    first_reviewer_name   VARCHAR(64)   NULL     COMMENT '最近一次初审的人的姓名',
    first_reviewed_at     DATETIME(3)   NULL     COMMENT '最近一次初审的时间',
    second_reviewer_id    BIGINT        NULL     COMMENT '最近一次复核的人的用户标识',
    second_reviewer_name  VARCHAR(64)   NULL     COMMENT '最近一次复核的人的姓名',
    second_reviewed_at    DATETIME(3)   NULL     COMMENT '最近一次复核的时间',
    review_note           VARCHAR(500)  NULL     COMMENT '最近一次审核写的依据：驳回的理由、要补充的内容、退回的原因',
    review_checks         VARCHAR(200)  NULL     COMMENT '初审对四项审核内容的结论，“编码=1或0”用逗号分开',
    registered_affiliates VARCHAR(2000) NULL     COMMENT '初审核对后拟登记的集团关联企业名称，换行分开',
    granted_valid_to      DATE          NULL     COMMENT '初审拟定的有效期至，复核通过时写进资格',
    decided_at            DATETIME(3)   NULL     COMMENT '有了最终结论（已通过、已驳回）的时间',
    created_at            DATETIME(3)   NOT NULL COMMENT '建立时间',
    updated_at            DATETIME(3)   NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (application_id) CLUSTERED,
    KEY idx_qa_status_submitted (status, submitted_at, application_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '厂家资格申请';
