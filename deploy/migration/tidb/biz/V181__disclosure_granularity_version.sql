-- 分品类披露粒度生效过的各个版本（T-M4-03）。一个大类的一个版本一行，只增不改：生效以后的版本不能改，只能出新版本（SM-26）。
-- 版本号 0 是起步值（没有对应的变更，生效时间为空）；以后每生效一条变更加一，和参数中心里这个对象的版本号一致。
-- 用来回答“某个时刻生效的是哪一版”：取生效时间不晚于那个时刻的最大版本，没有就是 0 版。
-- 不是大表：一个大类一年改不了几次。按主键前缀（大类编码）读一个大类的全部版本。
CREATE TABLE disclosure_granularity_version (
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
