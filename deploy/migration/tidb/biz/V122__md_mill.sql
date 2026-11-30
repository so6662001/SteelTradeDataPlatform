-- 生产厂家（T-M1-03，需求 10.2“生产厂家与品牌”、MD-31，PRD 05 第 3 节 BRAND 的“生产厂家”和“所属集团”，PG-O07“生产厂家与品牌”）。
-- 一行是一个生产厂家的标准名，是品牌“所属的生产厂家”。数据维度叫“生产厂家”（需求 V0.13），表名、列名沿用 mill。
-- 这里的生产厂家是货物的生产方，不等于平台上的企业：它入驻没有、对应哪家企业，记在它名下每个品牌的归属上（md_brand.owner_enterprise_id）。
-- 标准名归一以后全平台不重复。企业上传的写法不到这张表里匹配，匹配用的词在 md_brand_alias（生产厂家的名字要参与匹配时登记成品牌的别名）。
-- 全平台几百到几千行，不是大表，不分区。
CREATE TABLE md_mill (
    mill_id     BIGINT      NOT NULL COMMENT '生产厂家标识，雪花标识；种子数据用固定的小数字',
    name        VARCHAR(64) NOT NULL COMMENT '生产厂家的标准名',
    name_norm   VARCHAR(64) NOT NULL COMMENT '归一以后的标准名：全角转半角、去掉空白、转小写；判重用',
    group_name  VARCHAR(64) NULL COMMENT '所属集团，给人看的文字；没有登记时为空',
    row_version INT         NOT NULL COMMENT '行的版本号，每次变更加 1',
    created_by  BIGINT      NOT NULL COMMENT '新增的人的用户标识；种子数据是 0',
    created_at  DATETIME(3) NOT NULL COMMENT '新增时间，按数据库的时钟',
    updated_by  BIGINT      NOT NULL COMMENT '最后一次变更的人的用户标识',
    updated_at  DATETIME(3) NOT NULL COMMENT '最后一次变更的时间，按数据库的时钟',
    PRIMARY KEY (mill_id) CLUSTERED,
    UNIQUE KEY uk_md_mill_name_norm (name_norm)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '生产厂家';
