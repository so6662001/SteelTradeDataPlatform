-- 品牌的匹配词表：品牌名称和简称、别名都在这里（T-M1-03，PRD 05 第 3 节 BRAND_ALIAS，MD-02、MD-31 第 3 点）。
-- 品牌的识别和别名匹配在大类内进行，所以一个词在品牌适用的每个大类里各有一行：
-- 企业上传的生产厂家或品牌写法归一以后，按“大类 + 归一以后的词”到这里精确查找，找到的那一行指向品牌。
-- 同一个大类里归一以后的词不能重复，由唯一键保证（同一大类内品牌不能重名，别名也不能撞）；不同大类里可以有同名的品牌。
-- 品牌的大类或别名变了，这个品牌的行整个重写。品牌停用以后它的词仍然占着。
-- 行数是“词数 × 适用的大类数”，全平台几万行以内，不是大表，不分区。
CREATE TABLE md_brand_alias (
    alias_id      BIGINT      NOT NULL COMMENT '雪花标识；初始数据和种子数据用固定的小数字。同一个品牌的别名按它从小到大就是登记的先后',
    brand_id      BIGINT      NOT NULL COMMENT '这个词指向的品牌',
    category_code VARCHAR(32) NOT NULL COMMENT '在哪个大类里匹配',
    alias         VARCHAR(64) NOT NULL COMMENT '词的原样',
    alias_norm    VARCHAR(64) NOT NULL COMMENT '归一以后的词：全角转半角、去掉空白、转小写',
    kind          VARCHAR(8)  NOT NULL COMMENT 'NAME 品牌名称，ALIAS 简称、别名',
    created_by    BIGINT      NOT NULL COMMENT '加进来的人的用户标识；初始数据是 0',
    created_at    DATETIME(3) NOT NULL COMMENT '加进来的时间，按数据库的时钟',
    PRIMARY KEY (alias_id) CLUSTERED,
    UNIQUE KEY uk_md_brand_alias_category_norm (category_code, alias_norm),
    KEY idx_md_brand_alias_brand (brand_id, kind)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '品牌的名称和别名';
