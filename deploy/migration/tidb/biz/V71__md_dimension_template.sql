-- 统计维度模板（T-M1-01，PRD 05 第 3 节 DIMENSION_TEMPLATE，需求附录 B，PRD README 第 4 节 G-05）。
-- 五个模板：建材、板材、管材、型材、其他。每个品名归属其中一个（MD-18）。
-- 这张表只有“有哪几个模板、各能用于哪种计量”；模板里有哪些维度在 md_dimension_template_dim。
-- ER 里的 rollup_path（披露层级路径）、version 由 T-M1-02 做，这里没有建列。
CREATE TABLE md_dimension_template (
    template_id     BIGINT      NOT NULL COMMENT '模板标识，雪花标识；初始数据用固定的小数字',
    template_code   VARCHAR(16) NOT NULL COMMENT '模板编码：CONSTRUCTION 建材，PLATE 板材，PIPE 管材，SECTION 型材，OTHER 其他',
    name            VARCHAR(32) NOT NULL COMMENT '模板名称',
    allows_quantity TINYINT(1)  NOT NULL COMMENT '能不能用于按数量计量的品名：1 能，0 只能用于按吨位的',
    sort_no         INT         NOT NULL COMMENT '排序号，小的在前',
    created_at      DATETIME(3) NOT NULL COMMENT '新增时间，按数据库的时钟',
    PRIMARY KEY (template_id) CLUSTERED,
    UNIQUE KEY uk_md_dimension_template_code (template_code)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '统计维度模板';
