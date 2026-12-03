-- 分品类披露粒度现行表的两列改口径（T-M4-24、T-M4-25）。只改列的定义和注释，不动数据（数据在 V282）。
-- 一、sub_product_region（品名以下层级可组合的地区）只能是 NATIONAL 全国：业务方 2026-12-01 确认品名以下的数只出全国的
--     （需求文档 21.21，PV-61、PV-112），不能配到省、市。列还是 NOT NULL；以前写过的 PROVINCE、CITY 在 V282 里改成 NATIONAL。
--     以后放开分省、分市是放宽，要另排任务改代码，这张表里没有、也不要加控制它的开关列。
-- 二、whole_period（品名以下查询的整周期）改成可以为空：为空表示这个大类不单独设，跟全平台默认值
--     （平台参数 disclosure.wholePeriod，起步值旬；业务方 2026-12-03 确认“参数页定全平台默认值，主数据工作台可按品类单独设，
--     单独设的不得比默认值更细”，需求文档 21.23，PV-133）。实际执行的值由程序算：默认值和单独设的值里更粗的。
-- 表很小（一个大类一行），改列定义不涉及重写大表。
ALTER TABLE disclosure_granularity
    MODIFY COLUMN sub_product_region VARCHAR(16) NOT NULL COMMENT '品名以下层级可组合的地区：只能是 NATIONAL 全国；2026-12 以前写过 PROVINCE 省、CITY 地级市，已由 V282 改成全国',
    MODIFY COLUMN whole_period VARCHAR(16) NULL COMMENT '这个大类单独设的品名以下查询的整周期（品名以下层级可组合的最细时间）：TEN_DAY 旬，MONTH 月，QUARTER 季，YEAR 年；为空是不单独设，跟全平台默认值。实际执行的取它和默认值里更粗的';
