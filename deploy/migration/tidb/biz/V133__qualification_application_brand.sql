-- 资格申请里申报的自有品牌（T-M1-08，UP-113、OP-25）：每次提交写一组，按提交序号留着。
-- 初审决定每个品牌关联不关联；资格生效（复核通过）时把决定关联的那几行标成“已登记”，同一家厂家以前登记的取消。
-- “这个品牌已经关联到别的厂家”就查这张表里已登记的行（按归一后的品牌名）。品牌主数据由材质、厂家与品牌的任务维护，这里不建关联。
-- 不是大表。按 (application_id, submit_seq) 走 idx_qab_application；查重、取一家厂家登记的品牌走另两个索引。
CREATE TABLE qualification_application_brand (
    brand_id       BIGINT       NOT NULL COMMENT '这一行的标识，雪花',
    application_id BIGINT       NOT NULL COMMENT '申请标识',
    submit_seq     INT          NOT NULL COMMENT '第几次提交',
    enterprise_id  BIGINT       NOT NULL COMMENT '申请企业的企业标识',
    brand_name     VARCHAR(100) NOT NULL COMMENT '品牌名称，企业填的',
    name_key       VARCHAR(100) NOT NULL COMMENT '归一后的品牌名（去掉空白、英文转小写），查重用',
    category_codes VARCHAR(400) NOT NULL COMMENT '适用的资格大类，编码用逗号分开',
    proof_type     VARCHAR(32)  NOT NULL COMMENT '归属证明：TRADEMARK_CERTIFICATE 商标注册证，TRADEMARK_LICENSE 商标授权文件，QUALITY_CERTIFICATE 质量证明书或合格证样本',
    aliases        VARCHAR(500) NULL     COMMENT '这个品牌在 ERP 里的其他写法，换行分开',
    link_decision  TINYINT      NULL     COMMENT '初审的决定：1 关联到这家厂家，0 不关联。还没有初审为空',
    registered     TINYINT      NOT NULL COMMENT '是不是这家厂家现在登记的品牌：1 是，0 不是',
    created_at     DATETIME(3)  NOT NULL COMMENT '提交时间',
    updated_at     DATETIME(3)  NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (brand_id) CLUSTERED,
    KEY idx_qab_application (application_id, submit_seq),
    KEY idx_qab_name (name_key, registered),
    KEY idx_qab_enterprise (enterprise_id, registered)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '资格申请里申报的自有品牌';
