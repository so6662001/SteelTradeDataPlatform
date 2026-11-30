-- 按数量计量的品名可以换算的上传单位（T-M1-01，MD-22，PG-O07“品名归属与计量单位”）。
-- 上传的单位和标准数量单位不同时，这里有换算关系的按比例换算，没有的拒收（UNIT_MISMATCH）。
-- 吨位和数量之间不换算，这张表只管数量单位之间的固定换算。
CREATE TABLE md_product_unit_conv (
    conv_id     BIGINT         NOT NULL COMMENT '雪花标识；初始数据用固定的小数字',
    product_id  BIGINT         NOT NULL COMMENT '品名标识',
    upload_unit VARCHAR(8)     NOT NULL COMMENT '上传时的单位写法',
    factor      DECIMAL(18, 6) NOT NULL COMMENT '1 个上传单位等于多少个标准数量单位，大于 0',
    created_by  BIGINT         NOT NULL COMMENT '新增的人的用户标识；初始数据是 0',
    created_at  DATETIME(3)    NOT NULL COMMENT '新增时间，按数据库的时钟',
    PRIMARY KEY (conv_id) CLUSTERED,
    UNIQUE KEY uk_md_product_unit_conv (product_id, upload_unit)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '品名可以换算的上传单位';
