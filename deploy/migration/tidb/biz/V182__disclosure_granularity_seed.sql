-- 分品类披露粒度的起步值（T-M4-03）。九个大类各一行，现行表和版本表各写一份（版本号 0）。
-- 出处：原型 docs/prototype/assets/js/mock.js 的 categories（各大类的最细地区、最细时间、标准化深度）和
-- DIM_OPT.d2Combo（品名以下层级可组合的最细地区和时间：起步为省和月，热轧板卷为地级市和旬）。
-- 其中“品名以下查询的整周期”起步值月、热轧板卷旬，是需求文档的〔推断 N-89〕，业务方还没有确认；确认以后要改的，
-- 由运营在平台运营后台提交变更、另一个人复核，不再改这个脚本。
-- 规格层级取各大类当前的标准化深度（PV-63：下钻层级受各品类标准化深度限制）：L4 规格段，L3 材质，L2 品名。
INSERT INTO disclosure_granularity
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

INSERT INTO disclosure_granularity_version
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
