-- 品牌（T-M1-03，MD-31，PRD 05 第 3 节 BRAND，PG-O07“生产厂家与品牌”）。钢材、非钢材的品牌都在这里。
-- 一行是一个品牌：所属的生产厂家、品牌名称、归属（登记在哪家企业名下）。适用的大类在 md_brand_category，匹配用的词在 md_brand_alias。
-- 品牌只在它适用的大类内识别和匹配，不同大类里同名的品牌是两行（MD-31 第 3 点），所以品牌名称本身没有唯一键，唯一性在 md_brand_alias 上按大类保证。
-- 品牌名称建好以后不改：要改名就新增品牌，把旧名登记成别名（原型的编辑表单）。
-- owner_enterprise_id 是这个品牌登记在哪家企业名下，用货袋子的企业标识（和企业档案是同一个标识），这里不建外键、不读企业表。
--   为空就是没有关联：所属的生产厂家还没有入驻，或者资格还在审核。没有关联的品牌对所有厂家都算“其他品牌”。
--   关联错了会让一家厂家把别家的品牌看成本厂，是披露事故（MD-31 第 4 点）：关联要带归属依据，变更要另一人复核（主数据变更流程）。
-- standard_value = 1 的是标准值“无品牌”：全平台只有一行，不对应生产厂家，不能关联企业，永远计入“其他品牌”（MD-31 第 5 点）。
-- 全平台几千行，不是大表，不分区。
CREATE TABLE md_brand (
    brand_id            BIGINT       NOT NULL COMMENT '品牌标识，雪花标识；初始数据和种子数据用固定的小数字',
    mill_id             BIGINT       NULL COMMENT '所属的生产厂家；标准值“无品牌”为空',
    name                VARCHAR(64)  NOT NULL COMMENT '品牌名称，建好以后不改',
    standard_value      TINYINT(1)   NOT NULL COMMENT '是不是标准值“无品牌”：1 是，0 不是',
    owner_enterprise_id BIGINT       NULL COMMENT '登记在哪家企业名下，货袋子的企业标识；没有关联时为空',
    owner_basis         VARCHAR(200) NULL COMMENT '归属依据：商标注册号或授权文件；没有关联时为空',
    link_note           VARCHAR(100) NULL COMMENT '没有关联的说明，例如“该厂家尚未入驻”；已经关联或者没有说明时为空',
    status              VARCHAR(16)  NOT NULL COMMENT 'ENABLED 启用，DISABLED 停用。停用的品牌不再匹配，也不算任何厂家的本厂品牌，它的词仍然占着',
    row_version         INT          NOT NULL COMMENT '行的版本号，每次变更（包括只改别名、适用的大类）加 1',
    created_by          BIGINT       NOT NULL COMMENT '新增的人的用户标识；初始数据是 0',
    created_at          DATETIME(3)  NOT NULL COMMENT '新增时间，按数据库的时钟',
    updated_by          BIGINT       NOT NULL COMMENT '最后一次变更的人的用户标识',
    updated_at          DATETIME(3)  NOT NULL COMMENT '最后一次变更的时间，按数据库的时钟',
    PRIMARY KEY (brand_id) CLUSTERED,
    KEY idx_md_brand_owner (owner_enterprise_id, brand_id),
    KEY idx_md_brand_mill (mill_id, brand_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '品牌';
