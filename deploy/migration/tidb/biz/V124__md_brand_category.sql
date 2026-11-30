-- 品牌适用的大类（T-M1-03，MD-31：每条品牌记录登记适用的大类；品牌只在这些大类内识别和匹配）。
-- 一行是“这个品牌适用于这个大类”。大类用品类树的编码（md_category.category_code），不建外键。
-- 两种查法：按大类列出品牌并按品牌标识翻页（唯一键），按品牌取它的大类（索引）。
-- 行数是品牌数的一两倍，不是大表，不分区。
CREATE TABLE md_brand_category (
    id            BIGINT      NOT NULL COMMENT '雪花标识；初始数据和种子数据用固定的小数字',
    brand_id      BIGINT      NOT NULL COMMENT '品牌标识',
    category_code VARCHAR(32) NOT NULL COMMENT '大类编码',
    created_by    BIGINT      NOT NULL COMMENT '加进来的人的用户标识；初始数据是 0',
    created_at    DATETIME(3) NOT NULL COMMENT '加进来的时间，按数据库的时钟',
    PRIMARY KEY (id) CLUSTERED,
    UNIQUE KEY uk_md_brand_category (category_code, brand_id),
    KEY idx_md_brand_category_brand (brand_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '品牌适用的大类';
