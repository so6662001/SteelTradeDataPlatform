-- 标准品名（T-M1-01，PRD 05 第 3 节 PRODUCT，需求 10.2、10.4，MD-15、MD-18、MD-22、MD-24，PG-O07）。
-- 品名归属一个大类、一个统计维度模板；计量类型跟着大类走，不在这里另存。
-- 每个大类有一个“其他品名”归口（long_tail = 1），接收暂时归不了类的品名，只参与大类级的聚合（MD-15）。
-- 标准品名在全平台不重名（PG-O07“新增标准品名”），由 name_key 上的唯一键保证；每个大类的归口项都叫“其他品名”，
-- 所以归口项的 name_key 不是名称，是“#”加大类标识，这样一个大类也只能有一个归口项。
-- 按数量计量的品名有一个标准数量单位（MD-22）；按吨位的和归口项没有。
-- 型材的第二维度按品名固定用公斤段还是负差段（已确认，2026-11-25），没有配置的只披露到规格（MD-24）。
-- 全平台几十行到几百行，不是大表，不分区。
CREATE TABLE md_product (
    product_id        BIGINT      NOT NULL COMMENT '品名标识，雪花标识；初始数据用固定的小数字',
    category_id       BIGINT      NOT NULL COMMENT '所属大类',
    name              VARCHAR(32) NOT NULL COMMENT '标准品名；归口项固定叫“其他品名”',
    name_key          VARCHAR(40) NOT NULL COMMENT '判重用的键：归口项以外的品名就是名称；归口项是“#”加大类标识',
    template_id       BIGINT      NOT NULL COMMENT '归属的统计维度模板',
    std_quantity_unit VARCHAR(8)  NULL COMMENT '标准数量单位；按吨位计量的品名和归口项为空',
    dim2_type         VARCHAR(16) NULL COMMENT '型材的第二维度：KG 公斤段，NEG_TOLERANCE 负差段；不是型材模板或者没有配置时为空',
    kg_basis          VARCHAR(16) NULL COMMENT '公斤数的口径：PER_METER 每米重量，PER_PIECE 单支重量；第二维度不是公斤段时为空',
    long_tail         TINYINT(1)  NOT NULL COMMENT '是不是“其他品名”归口：1 是，0 不是',
    sort_no           INT         NOT NULL COMMENT '在大类里的排序号，小的在前；归口项排在最后',
    status            VARCHAR(16) NOT NULL COMMENT 'ENABLED 启用，DISABLED 停用',
    row_version       INT         NOT NULL COMMENT '行的版本号，品名或它的配置、换算、兼容性规则每次变更加 1：用来发现读出来以后被别人改过',
    created_by        BIGINT      NOT NULL COMMENT '新增的人的用户标识；初始数据是 0',
    created_at        DATETIME(3) NOT NULL COMMENT '新增时间，按数据库的时钟',
    updated_by        BIGINT      NOT NULL COMMENT '最后一次变更的人的用户标识',
    updated_at        DATETIME(3) NOT NULL COMMENT '最后一次变更的时间，按数据库的时钟',
    PRIMARY KEY (product_id) CLUSTERED,
    UNIQUE KEY uk_md_product_name_key (name_key),
    KEY idx_md_product_category (category_id, sort_no)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '标准品名';
