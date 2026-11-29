-- 标准仓库的匹配词表：标准名称和别名都在这里，一个词一行（T-M1-04，MD-02：每个标准值可以有多个别名，用于自动匹配）。
-- 同一个地级市里，标准名称和别名归一以后不能重复，由唯一键保证；不同的市可以同名。
-- 企业上传的仓库名归一以后到这里精确查找。仓库停用以后它的词仍然占着；合并以后，被合并仓库的词全部改指目标仓库。
-- 全国一两万行，不是大表，不分区。
CREATE TABLE md_warehouse_alias (
    alias_id     BIGINT      NOT NULL COMMENT '雪花标识',
    warehouse_id BIGINT      NOT NULL COMMENT '这个词指向的标准仓库',
    city_code    CHAR(6)     NOT NULL COMMENT '仓库所在的地级代码，和 md_warehouse.city_code 一致',
    alias        VARCHAR(64) NOT NULL COMMENT '词的原样',
    alias_norm   VARCHAR(64) NOT NULL COMMENT '归一以后的词：全角转半角、去掉空白、转小写',
    kind         VARCHAR(8)  NOT NULL COMMENT 'NAME 标准名称，ALIAS 别名',
    source       VARCHAR(16) NOT NULL COMMENT 'STANDARD 标准名称，MANUAL 人工维护，RENAME 改名留下的旧名称，MERGE 合并迁入',
    created_by   BIGINT      NOT NULL COMMENT '加进来的人的用户标识',
    created_at   DATETIME(3) NOT NULL COMMENT '加进来的时间，按数据库的时钟',
    PRIMARY KEY (alias_id) CLUSTERED,
    UNIQUE KEY uk_md_warehouse_alias_city_norm (city_code, alias_norm),
    KEY idx_md_warehouse_alias_norm (alias_norm, warehouse_id),
    KEY idx_md_warehouse_alias_wh (warehouse_id, kind)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '标准仓库的标准名称和别名';
