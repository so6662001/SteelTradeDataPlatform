-- 标准规格清单和标准取值表（T-M1-02，MD-26、MD-27、MD-34、MD-35，PRD 05 第 3 节 STANDARD_VALUE）。
-- 一个品名的一个维度的一个标准取值一行。第一维度是规格的（管材、建材、型材、其他品类），这里就是“标准规格清单”；
-- 壁厚、厚度、宽度这些数值维度，这里就是“标准取值表”。清单不随上传的数据自动增减。
-- 状态：CANDIDATE 候选（还不单独成行），ENABLED 已启用，DISABLED 停用。只有已启用的才参与归一和披露。
-- 规格合并组（ER 里的 merge_group）在 md_dim_merge_group，三个方矩管品名共用，不记在这里。
-- 查法：按品名和维度列出、按写法精确匹配都走唯一键 (product_id, dim_id, match_key)；按 value_id 走主键。
CREATE TABLE md_dim_std_value (
    value_id     BIGINT        NOT NULL COMMENT '雪花标识；初始数据用固定的小数字',
    product_id   BIGINT        NOT NULL COMMENT '品名标识',
    dim_id       BIGINT        NOT NULL COMMENT '维度标识，同 md_dimension_template_dim.dim_id',
    code         VARCHAR(64)   NOT NULL COMMENT '标准写法：规格如 DN50、50*100、Φ108、HW200×200；数值取值是去掉末尾的 0 的数，如 2.75、1250',
    match_key    VARCHAR(64)   NOT NULL COMMENT '匹配用的写法：去掉空白、乘号统一成 *、直径符号统一成 Φ、字母大写以后的 code',
    num_value    DECIMAL(14,4) NULL COMMENT '数值取值的数值；规格为空',
    display_name VARCHAR(64)   NOT NULL COMMENT '显示的写法，如 2.0、DN50',
    sort_no      INT           NOT NULL COMMENT '在清单里的排序号，小的在前',
    status       VARCHAR(16)   NOT NULL COMMENT 'CANDIDATE 候选，ENABLED 已启用，DISABLED 停用',
    row_version  INT           NOT NULL COMMENT '每改一次加 1，用来发现同时进行的两个变更',
    created_by   BIGINT        NOT NULL COMMENT '提交新增的人；初始数据为 0',
    created_at   DATETIME(3)   NOT NULL COMMENT '新增时间，按数据库的时钟',
    updated_by   BIGINT        NOT NULL COMMENT '最后一次变更是谁提交的',
    updated_at   DATETIME(3)   NOT NULL COMMENT '最后一次变更的时间',
    PRIMARY KEY (value_id) CLUSTERED,
    UNIQUE KEY uk_md_dim_std_value_key (product_id, dim_id, match_key)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '标准规格清单和标准取值表';
