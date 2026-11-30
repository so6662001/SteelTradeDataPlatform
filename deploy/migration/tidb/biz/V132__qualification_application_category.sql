-- 资格申请里申报的资格大类和自产品名（T-M1-08，UP-113）：每次提交写一组，按提交序号留着。
-- 企业只插入；初审逐个大类给的结论（登记不登记、核实的自产品名）写在最近一次提交的那一组上。
-- 大类用品类主数据的大类编码，品名用品名标识，这里不建到品类表的关联。
-- 不是大表。只按 (application_id, submit_seq) 走主键读。
CREATE TABLE qualification_application_category (
    application_id       BIGINT        NOT NULL COMMENT '申请标识',
    submit_seq           INT           NOT NULL COMMENT '第几次提交',
    category_code        VARCHAR(32)   NOT NULL COMMENT '申报的资格大类的编码：大写字母、数字、下划线',
    steel                TINYINT       NOT NULL COMMENT '提交时这个大类是不是钢材：1 是，0 不是',
    declared_product_ids VARCHAR(1000) NOT NULL COMMENT '企业申报的自产品名，品名标识用逗号分开',
    decision             VARCHAR(16)   NULL     COMMENT '初审的结论：REGISTER 登记，NOT_REGISTER 不登记。还没有初审为空',
    verified_product_ids VARCHAR(1000) NULL     COMMENT '初审核实的自产品名，品名标识用逗号分开',
    created_at           DATETIME(3)   NOT NULL COMMENT '提交时间',
    updated_at           DATETIME(3)   NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (application_id, submit_seq, category_code) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '资格申请里申报的资格大类';
