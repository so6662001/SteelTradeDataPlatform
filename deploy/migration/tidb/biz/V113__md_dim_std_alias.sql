-- 标准规格的别名、标准取值的等价写法（T-M1-02，MD-26“等价写法”、MD-34“别名”、MD-40 待归一写法的处理）。
-- 一种写法对到一个标准取值。待归一队列里“对到已有的标准规格”“确认按公称口径还是按外径处理”生效以后就是这里的一行；
-- 后一种可以只对一家企业（enterprise_id 不是 0）。归一时先看这家企业自己的，再看全部企业的。
-- 公称口径的外径写法、英制俗称不在这里，在 md_dim_dn_map（焊管、镀锌管共用一张对照表）。
-- 查法：按写法精确匹配走唯一键；按取值列出它的别名走 idx_md_dim_std_alias_value。
CREATE TABLE md_dim_std_alias (
    alias_id      BIGINT      NOT NULL COMMENT '雪花标识',
    product_id    BIGINT      NOT NULL COMMENT '品名标识',
    dim_id        BIGINT      NOT NULL COMMENT '维度标识',
    match_key     VARCHAR(64) NOT NULL COMMENT '匹配用的写法，和 md_dim_std_value.match_key 同一种写法',
    enterprise_id BIGINT      NOT NULL COMMENT '只对哪家企业起作用；0 是全部企业',
    alias_text    VARCHAR(64) NOT NULL COMMENT '登记时的原写法',
    value_id      BIGINT      NOT NULL COMMENT '对到哪个标准取值',
    created_by    BIGINT      NOT NULL COMMENT '提交这次登记的人',
    created_at    DATETIME(3) NOT NULL COMMENT '生效时间，按数据库的时钟',
    PRIMARY KEY (alias_id) CLUSTERED,
    UNIQUE KEY uk_md_dim_std_alias_key (product_id, dim_id, match_key, enterprise_id),
    KEY idx_md_dim_std_alias_value (value_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '标准规格的别名和标准取值的等价写法';
