-- 型材理论重量表（T-M1-02，MD-21、MD-25）。一个品名的一个型号一行，记每米的理论重量。
-- 公斤段按“实际单重 ÷ 理论单重”的比值分段；这张表里没有的型号归“未分段”。公斤数和负差率的换算也用它。
-- 查法：按品名和型号走唯一键 (product_id, match_key)。
CREATE TABLE md_dim_theory_weight (
    weight_id    BIGINT        NOT NULL COMMENT '雪花标识；初始数据用固定的小数字',
    product_id   BIGINT        NOT NULL COMMENT '品名标识',
    model_code   VARCHAR(64)   NOT NULL COMMENT '型号的标准写法，如 HW200×200、∠50×5、20a',
    match_key    VARCHAR(64)   NOT NULL COMMENT '匹配用的写法，和 md_dim_std_value.match_key 同一种写法',
    kg_per_meter DECIMAL(10,3) NOT NULL COMMENT '每米的理论重量，千克',
    standard     VARCHAR(32)   NULL COMMENT '依据的标准；没有记的为空',
    row_version  INT           NOT NULL COMMENT '每改一次加 1',
    created_by   BIGINT        NOT NULL COMMENT '提交新增的人；初始数据为 0',
    created_at   DATETIME(3)   NOT NULL COMMENT '新增时间，按数据库的时钟',
    updated_by   BIGINT        NOT NULL COMMENT '最后一次变更是谁提交的',
    updated_at   DATETIME(3)   NOT NULL COMMENT '最后一次变更的时间',
    PRIMARY KEY (weight_id) CLUSTERED,
    UNIQUE KEY uk_md_dim_theory_weight_model (product_id, match_key)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '型材理论重量表';
