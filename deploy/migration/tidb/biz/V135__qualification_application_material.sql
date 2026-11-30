-- 资格申请用到的证明材料（T-M1-08，UP-113、OP-25）：每次提交写一组，按提交序号留着。
-- 一行是“这次提交里，这个文件对应材料清单的这一项（分大类的项还要指明是哪个大类）”。
-- 企业只插入；初审逐项核对的结论（相符、不符）写在最近一次提交的那一组上。
-- 不是大表。只按 (application_id, submit_seq) 走主键读。
CREATE TABLE qualification_application_material (
    application_id BIGINT      NOT NULL COMMENT '申请标识',
    submit_seq     INT         NOT NULL COMMENT '第几次提交',
    material_id    BIGINT      NOT NULL COMMENT '材料标识',
    item_id        BIGINT      NOT NULL COMMENT '对应材料清单的哪一项',
    category_code  VARCHAR(32) NULL     COMMENT '分大类的清单项对应的资格大类；不分大类的为空',
    verdict        VARCHAR(16) NULL     COMMENT '初审核对的结论：MATCHED 相符，UNMATCHED 不符。还没有核对为空',
    created_at     DATETIME(3) NOT NULL COMMENT '提交时间',
    updated_at     DATETIME(3) NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (application_id, submit_seq, material_id) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '资格申请用到的证明材料';
