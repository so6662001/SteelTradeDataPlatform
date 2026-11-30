-- 准入申请里申报的经营大类（T-M1-10，DN-129）：每次提交写一组，按提交序号留着，只插入不修改不删除。
-- 这里是“申请当时填的内容”；准入通过以后企业画像里的经营大类归上架与画像的任务（T-M1-11）另存。
-- 大类用品类主数据的大类编码（字符串），这里不建到品类表的关联。
-- 不是大表。只按 (application_id, submit_seq) 走主键读。
CREATE TABLE downstream_admission_category (
    application_id BIGINT      NOT NULL COMMENT '申请标识',
    submit_seq     INT         NOT NULL COMMENT '第几次提交',
    category_code  VARCHAR(32) NOT NULL COMMENT '经营大类的编码：大写字母、数字、下划线',
    is_main        TINYINT     NOT NULL COMMENT '是不是主营大类：1 是，0 不是。一次提交里正好一个是 1',
    created_at     DATETIME(3) NOT NULL COMMENT '提交时间',
    PRIMARY KEY (application_id, submit_seq, category_code) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '准入申请里申报的经营大类';
