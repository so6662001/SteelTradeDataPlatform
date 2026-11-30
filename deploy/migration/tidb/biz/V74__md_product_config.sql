-- 品名的标准化配置（T-M1-01，PRD 05 第 3 节 PRODUCT_CONFIG，需求 10.4、MD-11）。
-- 一个品名一行，和品名在同一个事务里建。这一批只有标准化深度；
-- ER 里的最细地区、时间、规格粒度，质量规则集，合理价格区间由后面的任务加列。
CREATE TABLE md_product_config (
    product_id BIGINT      NOT NULL COMMENT '品名标识',
    std_depth  TINYINT     NOT NULL COMMENT '标准化深度：1 大类，2 品名，3 材质，4 规格段，5 单规格。归口项固定是 1',
    updated_by BIGINT      NOT NULL COMMENT '最后一次变更的人的用户标识；初始数据是 0',
    updated_at DATETIME(3) NOT NULL COMMENT '最后一次变更的时间，按数据库的时钟',
    PRIMARY KEY (product_id) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '品名的标准化配置';
