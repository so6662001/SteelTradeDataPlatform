-- 分品类披露粒度现行的配置（T-M4-03，PRD 08 第 7.1 节“分品类的最细地区、时间、规格层级”“品名以下查询的整周期”，PV-61、PV-63、PV-133）。
-- 一个大类一行：这个大类现在最细可查到哪一级地区、时间、规格层级，品名以下层级可组合的最细地区，品名以下查询的整周期。
-- 修改走参数中心的双人复核（变更类型 DISCLOSURE_GRANULARITY，对象键是大类编码）；变更生效时，业务后台在生效的同一个事务里
-- 把新的一版写到这张表和 disclosure_granularity_version。这张表是给查询引擎、披露组件以后读“现行配置”用的。
-- 表里没有行的大类（以后新建的大类）按最粗的一组算，见 backend/README.md“披露参数与分品类披露粒度”。
-- 不是大表：一个大类一行，现在 9 行。按主键点查；整张读出来也只有几十行。
CREATE TABLE disclosure_granularity (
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
