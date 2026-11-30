USE sdp_biz;
DROP TABLE IF EXISTS it_dsc_try_granularity;
DROP TABLE IF EXISTS it_dsc_try_granularity_version;






CREATE TABLE it_dsc_try_granularity (
    category_code      VARCHAR(32)  NOT NULL COMMENT '大类编码（md_category.category_code）',
    finest_region      VARCHAR(16)  NOT NULL COMMENT '品名一级及以上最细可查的地区：CITY 地级市，PROVINCE 省',
    finest_time        VARCHAR(16)  NOT NULL COMMENT '品名一级及以上最细可查的时间：DAY 日，WEEK 周，TEN_DAY 旬，MONTH 月',
    spec_level         VARCHAR(16)  NOT NULL COMMENT '最细可查的规格层级：PRODUCT 品名，MATERIAL 材质，SPEC_BAND 规格段',
    sub_product_region VARCHAR(16)  NOT NULL COMMENT '品名以下层级可组合的最细地区：CITY 地级市，PROVINCE 省',
    whole_period       VARCHAR(16)  NOT NULL COMMENT '品名以下查询的整周期（品名以下层级可组合的最细时间）：TEN_DAY 旬，MONTH 月，QUARTER 季，YEAR 年',
    version_no         INT          NOT NULL COMMENT '现行的是第几个生效版本；0 是起步值，还没有生效过任何变更',
    effective_from     DATETIME(3)  NULL COMMENT '现行版本实际生效的时间；起步值为空',
    change_id          BIGINT       NULL COMMENT '对应的变更标识（param_change.change_id）；起步值为空',
    updated_at         DATETIME(3)  NOT NULL COMMENT '这一行最后一次更新的时间',
    PRIMARY KEY (category_code) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '分品类披露粒度现行的配置';




CREATE TABLE it_dsc_try_granularity_version (
    category_code      VARCHAR(32)  NOT NULL COMMENT '大类编码（md_category.category_code）',
    version_no         INT          NOT NULL COMMENT '版本号；0 是起步值',
    finest_region      VARCHAR(16)  NOT NULL COMMENT '品名一级及以上最细可查的地区：CITY 地级市，PROVINCE 省',
    finest_time        VARCHAR(16)  NOT NULL COMMENT '品名一级及以上最细可查的时间：DAY 日，WEEK 周，TEN_DAY 旬，MONTH 月',
    spec_level         VARCHAR(16)  NOT NULL COMMENT '最细可查的规格层级：PRODUCT 品名，MATERIAL 材质，SPEC_BAND 规格段',
    sub_product_region VARCHAR(16)  NOT NULL COMMENT '品名以下层级可组合的最细地区：CITY 地级市，PROVINCE 省',
    whole_period       VARCHAR(16)  NOT NULL COMMENT '品名以下查询的整周期：TEN_DAY 旬，MONTH 月，QUARTER 季，YEAR 年',
    effective_from     DATETIME(3)  NULL COMMENT '这一版实际生效的时间；起步值为空',
    change_id          BIGINT       NULL COMMENT '对应的变更标识（param_change.change_id）；起步值为空',
    created_at         DATETIME(3)  NOT NULL COMMENT '这一行写入的时间',
    PRIMARY KEY (category_code, version_no) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '分品类披露粒度生效过的各个版本';






INSERT INTO it_dsc_try_granularity
    (category_code, finest_region, finest_time, spec_level, sub_product_region, whole_period, version_no, effective_from, change_id, updated_at)
VALUES
    ('CONSTRUCTION_STEEL', 'CITY',     'DAY',     'SPEC_BAND', 'PROVINCE', 'MONTH',   0, NULL, NULL, NOW(3)),
    ('HOT_ROLLED_COIL',    'CITY',     'DAY',     'SPEC_BAND', 'CITY',     'TEN_DAY', 0, NULL, NULL, NOW(3)),
    ('MEDIUM_PLATE',       'CITY',     'DAY',     'SPEC_BAND', 'PROVINCE', 'MONTH',   0, NULL, NULL, NOW(3)),
    ('COLD_ROLLED_COATED', 'CITY',     'DAY',     'MATERIAL',  'PROVINCE', 'MONTH',   0, NULL, NULL, NOW(3)),
    ('PIPE',               'CITY',     'DAY',     'SPEC_BAND', 'PROVINCE', 'MONTH',   0, NULL, NULL, NOW(3)),
    ('SECTION_STEEL',      'CITY',     'DAY',     'SPEC_BAND', 'PROVINCE', 'MONTH',   0, NULL, NULL, NOW(3)),
    ('SPECIAL_STEEL',      'PROVINCE', 'TEN_DAY', 'MATERIAL',  'PROVINCE', 'MONTH',   0, NULL, NULL, NOW(3)),
    ('STAINLESS_STEEL',    'PROVINCE', 'TEN_DAY', 'PRODUCT',   'PROVINCE', 'MONTH',   0, NULL, NULL, NOW(3)),
    ('AUX_MATERIAL',       'PROVINCE', 'DAY',     'SPEC_BAND', 'PROVINCE', 'MONTH',   0, NULL, NULL, NOW(3));

INSERT INTO it_dsc_try_granularity_version
    (category_code, version_no, finest_region, finest_time, spec_level, sub_product_region, whole_period, effective_from, change_id, created_at)
VALUES
    ('CONSTRUCTION_STEEL', 0, 'CITY',     'DAY',     'SPEC_BAND', 'PROVINCE', 'MONTH',   NULL, NULL, NOW(3)),
    ('HOT_ROLLED_COIL',    0, 'CITY',     'DAY',     'SPEC_BAND', 'CITY',     'TEN_DAY', NULL, NULL, NOW(3)),
    ('MEDIUM_PLATE',       0, 'CITY',     'DAY',     'SPEC_BAND', 'PROVINCE', 'MONTH',   NULL, NULL, NOW(3)),
    ('COLD_ROLLED_COATED', 0, 'CITY',     'DAY',     'MATERIAL',  'PROVINCE', 'MONTH',   NULL, NULL, NOW(3)),
    ('PIPE',               0, 'CITY',     'DAY',     'SPEC_BAND', 'PROVINCE', 'MONTH',   NULL, NULL, NOW(3)),
    ('SECTION_STEEL',      0, 'CITY',     'DAY',     'SPEC_BAND', 'PROVINCE', 'MONTH',   NULL, NULL, NOW(3)),
    ('SPECIAL_STEEL',      0, 'PROVINCE', 'TEN_DAY', 'MATERIAL',  'PROVINCE', 'MONTH',   NULL, NULL, NOW(3)),
    ('STAINLESS_STEEL',    0, 'PROVINCE', 'TEN_DAY', 'PRODUCT',   'PROVINCE', 'MONTH',   NULL, NULL, NOW(3)),
    ('AUX_MATERIAL',       0, 'PROVINCE', 'DAY',     'SPEC_BAND', 'PROVINCE', 'MONTH',   NULL, NULL, NOW(3));
ANALYZE TABLE it_dsc_try_granularity;
ANALYZE TABLE it_dsc_try_granularity_version;
SELECT COUNT(*) FROM it_dsc_try_granularity;
SELECT COUNT(*) FROM it_dsc_try_granularity_version;
SELECT g.category_code, c.name, g.spec_level, c.status FROM it_dsc_try_granularity g LEFT JOIN md_category c ON c.category_code = g.category_code ORDER BY c.sort_no;
EXPLAIN SELECT category_code, finest_region, finest_time, spec_level, sub_product_region, whole_period, version_no, effective_from, change_id FROM it_dsc_try_granularity WHERE category_code = 'PIPE';
EXPLAIN SELECT category_code, finest_region, finest_time, spec_level, sub_product_region, whole_period, version_no, effective_from, change_id FROM it_dsc_try_granularity WHERE category_code >= '' ORDER BY category_code LIMIT 1000;
EXPLAIN SELECT category_code, version_no, finest_region, finest_time, spec_level, sub_product_region, whole_period, effective_from, change_id FROM it_dsc_try_granularity_version WHERE category_code = 'PIPE' ORDER BY version_no DESC LIMIT 500;
EXPLAIN SELECT category_code, version_no, finest_region, finest_time, spec_level, sub_product_region, whole_period, effective_from, change_id FROM it_dsc_try_granularity_version WHERE category_code = 'PIPE' AND version_no = 0;
DROP TABLE it_dsc_try_granularity;
DROP TABLE it_dsc_try_granularity_version;
