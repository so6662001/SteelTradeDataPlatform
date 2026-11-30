-- 统计维度模板里的维度（T-M1-01，PRD 05 第 3 节 DIMENSION_TEMPLATE 的 dimensions：名称、类型、单位、是否必填）。
-- 一个模板里的一个维度一行：排第几、叫什么、离散还是连续、单位、下游上传用哪个字段、是不是必备维度。
-- 这里只回答“每个品名用哪些统计维度”（品名 → 模板 → 维度）。维度的取值表、分段、披露层级路径由 T-M1-02 做，
-- 用 (template_id, dim_code) 指到这里的一行。
CREATE TABLE md_dimension_template_dim (
    dim_id      BIGINT       NOT NULL COMMENT '维度标识，雪花标识；初始数据用固定的小数字',
    template_id BIGINT       NOT NULL COMMENT '属于哪个模板',
    seq         INT          NOT NULL COMMENT '在模板里排第几，从 1 起',
    dim_code    VARCHAR(32)  NOT NULL COMMENT '维度编码，大写字母、数字、下划线，在一个模板里不重复',
    name        VARCHAR(32)  NOT NULL COMMENT '维度名称',
    value_kind  VARCHAR(16)  NOT NULL COMMENT '取值是哪一类：DISCRETE 离散，CONTINUOUS 连续',
    unit        VARCHAR(16)  NULL COMMENT '单位；没有单位时为空',
    api_field   VARCHAR(64)  NOT NULL COMMENT '下游上传时用的字段名',
    required    TINYINT(1)   NOT NULL COMMENT '是不是必备维度：1 是，0 不是',
    note        VARCHAR(200) NULL COMMENT '说明；没有时为空',
    created_at  DATETIME(3)  NOT NULL COMMENT '新增时间，按数据库的时钟',
    PRIMARY KEY (dim_id) CLUSTERED,
    UNIQUE KEY uk_md_dimension_template_dim_seq (template_id, seq),
    UNIQUE KEY uk_md_dimension_template_dim_code (template_id, dim_code)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '统计维度模板里的维度';
