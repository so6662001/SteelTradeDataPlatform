-- 可见范围变更的操作记录（T-M1-09，US-O05“全程留痕”，原型“操作记录”页签）：发起、资格审核的结论、复核、撤回、执行各记一行，
-- 只插入不修改不删除。完整的前后值在审计库里；这里是给业务页面看的记录，带着当时的购买主体和企业名称，列表不用再连表。
-- 不是大表。一张变更单的记录走 idx_scr_change；运营看全部走主键，键集分页。
CREATE TABLE scope_change_record (
    record_id       BIGINT       NOT NULL COMMENT '记录标识，雪花',
    change_id       BIGINT       NOT NULL COMMENT '变更单标识',
    change_no       VARCHAR(32)  NOT NULL COMMENT '变更单编号',
    buyer_name      VARCHAR(200) NOT NULL COMMENT '当时购买主体的名称',
    enterprise_id   BIGINT       NOT NULL COMMENT '资格登记在哪家企业名下',
    enterprise_name VARCHAR(200) NOT NULL COMMENT '当时这家企业的名称',
    action          VARCHAR(24)  NOT NULL COMMENT '做了什么：SUBMIT 发起，QUALIFICATION_PASS 资格审核通过，QUALIFICATION_REJECT 资格审核不通过，REVIEW_APPROVE 复核通过，REVIEW_REJECT 复核驳回，WITHDRAW 发起人撤回，EXECUTE 到生效日执行',
    to_status       VARCHAR(24)  NOT NULL COMMENT '变更单之后的状态',
    actor           VARCHAR(16)  NOT NULL COMMENT '谁做的：ENTERPRISE_ADMIN 厂家的企业管理员，OPERATOR 运营，SCHEDULER 调度任务',
    operator_id     BIGINT       NULL     COMMENT '操作人的用户标识；调度任务为空',
    operator_name   VARCHAR(64)  NOT NULL COMMENT '操作人的姓名；调度任务是“系统”',
    note            VARCHAR(500) NULL     COMMENT '原因、依据、执行的结果',
    created_at      DATETIME(3)  NOT NULL COMMENT '发生的时间',
    PRIMARY KEY (record_id) CLUSTERED,
    KEY idx_scr_change (change_id, record_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '可见范围变更的操作记录';
