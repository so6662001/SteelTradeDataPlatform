-- 资格的审核与变更记录（T-M1-08，PRD 05 的 QUALIFICATION_REVIEW，OP-25）：提交、初审、复核、发起到期复核、
-- 暂停、恢复、到期、撤销各记一行，只插入不修改不删除。厂家端的“审核与变更记录”、运营的“操作记录”都读它。
-- 完整的前后值在审计库里；这里是给业务页面看的记录。
-- 不是大表。一份资格的记录走 idx_qr_qualification；运营看全部走主键，键集分页。
CREATE TABLE qualification_review (
    record_id        BIGINT       NOT NULL COMMENT '记录标识，雪花',
    qualification_id BIGINT       NOT NULL COMMENT '所属的厂家资格',
    application_id   BIGINT       NULL     COMMENT '相关的申请；暂停、恢复、到期、撤销没有',
    enterprise_id    BIGINT       NOT NULL COMMENT '厂家的企业标识',
    enterprise_name  VARCHAR(200) NOT NULL COMMENT '当时的企业名称',
    step             VARCHAR(24)  NOT NULL COMMENT '环节：SUBMIT 提交，FIRST_REVIEW 初审，SECOND_REVIEW 复核，RENEWAL_START 发起到期复核，SUSPEND 暂停，RESUME 恢复，EXPIRE 到期，REVOKE 撤销',
    renewal          TINYINT      NOT NULL COMMENT '相关的申请是不是到期复核：1 是，0 不是',
    result           VARCHAR(16)  NULL     COMMENT '审核的结论：PASS 通过，REJECT 驳回，SUPPLEMENT 要求补充，RETURN 退回初审。不是审核的为空',
    from_status      VARCHAR(16)  NULL     COMMENT '资格原来的状态；原来没有申请过为空',
    to_status        VARCHAR(16)  NOT NULL COMMENT '资格之后的状态',
    actor            VARCHAR(16)  NOT NULL COMMENT '谁做的：ENTERPRISE_ADMIN 企业管理员，OPERATOR 运营，SCHEDULER 调度任务',
    operator_id      BIGINT       NULL     COMMENT '操作人的用户标识；调度任务为空',
    operator_name    VARCHAR(64)  NOT NULL COMMENT '操作人的姓名；调度任务是任务的名字',
    reason_code      VARCHAR(32)  NULL     COMMENT '暂停、撤销的原因',
    basis            VARCHAR(500) NULL     COMMENT '写明的依据或理由',
    created_at       DATETIME(3)  NOT NULL COMMENT '发生的时间',
    PRIMARY KEY (record_id) CLUSTERED,
    KEY idx_qr_qualification (qualification_id, record_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '厂家资格的审核与变更记录';
