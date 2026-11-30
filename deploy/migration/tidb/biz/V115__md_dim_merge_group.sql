-- 规格合并组（T-M1-02，MD-37，PRD 08 第 3.3 节）。把同一品名族的几个标准规格设成一组，组内的数据合在一起，对上游是一行。
-- 一个成员一行，没有单独的“组”表：组的名称就是成员用“/”连起来（如 40*80/60*60），按两边之和从小到大排。
-- 一个规格只能属于一个组，由主键 (spec_norm, match_key) 保证；一个组至少两个规格，由变更时的校验保证。
-- spec_norm 是品名族：归一方式相同的品名共用一套合并组，现在只有 SQUARE_TUBE（方矩管、镀锌带方矩管、热镀锌方矩管）。
CREATE TABLE md_dim_merge_group (
    spec_norm  VARCHAR(24) NOT NULL COMMENT '品名族，同 md_dim_def.spec_norm；现在只有 SQUARE_TUBE',
    match_key  VARCHAR(64) NOT NULL COMMENT '成员规格统一写法以后的样子',
    spec_code  VARCHAR(64) NOT NULL COMMENT '成员规格的标准写法，如 40*80',
    group_id   BIGINT      NOT NULL COMMENT '属于哪个组，雪花标识；初始数据用固定的小数字',
    created_by BIGINT      NOT NULL COMMENT '提交这次变更的人；初始数据为 0',
    created_at DATETIME(3) NOT NULL COMMENT '生效时间，按数据库的时钟',
    PRIMARY KEY (spec_norm, match_key) CLUSTERED,
    KEY idx_md_dim_merge_group_group (group_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '规格合并组的成员';
