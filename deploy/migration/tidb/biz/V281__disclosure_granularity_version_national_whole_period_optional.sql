-- 分品类披露粒度版本表的两列改口径（T-M4-24、T-M4-25），和 V280 对现行表做的一样。只改列的定义和注释，不动数据。
-- 新写进来的版本 sub_product_region 都是 NATIONAL；以前生效过的版本里的 PROVINCE、CITY 是历史，留着不改
-- （只有还停在起步值的大类的 0 版跟着现行表改，见 V282），程序读得出来，但不会按它执行。
-- whole_period 为空表示那一版没有单独设整周期。
ALTER TABLE disclosure_granularity_version
    MODIFY COLUMN sub_product_region VARCHAR(16) NOT NULL COMMENT '品名以下层级可组合的地区：新写的都是 NATIONAL 全国；2026-12 以前生效过的版本里有 PROVINCE 省、CITY 地级市，是历史，不改',
    MODIFY COLUMN whole_period VARCHAR(16) NULL COMMENT '这一版里这个大类单独设的品名以下查询的整周期：TEN_DAY 旬，MONTH 月，QUARTER 季，YEAR 年；为空是不单独设，跟全平台默认值';
