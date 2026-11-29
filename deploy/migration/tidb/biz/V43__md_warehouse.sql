-- 平台级的标准仓库（T-M1-04，PRD 05 第 3 节 STD_WAREHOUSE，需求 10.2：名称、地址、所在市，US-O12，PG-O08）。
-- 钢贸多用第三方仓库，多家企业共用同一个仓库，所以标准仓库是平台维护的，不属于哪一家企业。
-- 销量、库存的地区口径按仓库所在地（已确认 D-20）：所在的省、地级市定下来就不改，要改只能合并或新建。
-- 停用、合并都不删行：历史数据和企业的映射仍然指得到它。全国几千行，不是大表，不分区。
-- 四个列表用的索引（不分地区、按省、按市、按区县）都以仓库编码排序，后面带上状态和疑似重复的标记：
-- 列表的筛选在索引里就能做完，一页只读一页那么多行。
CREATE TABLE md_warehouse (
    warehouse_id   BIGINT       NOT NULL COMMENT '标准仓库标识，雪花标识',
    warehouse_code VARCHAR(24)  NOT NULL COMMENT '仓库编码，WH-地级代码-市内序号，例如 WH-320500-001',
    name           VARCHAR(64)  NOT NULL COMMENT '标准名称',
    province_code  CHAR(6)      NOT NULL COMMENT '所在的省级代码',
    city_code      CHAR(6)      NOT NULL COMMENT '所在的地级代码。统计的地区口径用它，建好以后不改',
    district_code  CHAR(6)      NULL COMMENT '所在的县级代码，只用于地址归属，可以没有',
    city_seq       INT          NOT NULL COMMENT '在所在地级市里的序号，从 1 起',
    address        VARCHAR(200) NOT NULL COMMENT '详细地址，可以是空串',
    address_norm   VARCHAR(200) NOT NULL COMMENT '归一以后的地址，用来判断疑似重复',
    status         VARCHAR(16)  NOT NULL COMMENT 'ENABLED 启用，DISABLED 停用，MERGED 已合并到别的仓库',
    dup_of_id      BIGINT       NULL COMMENT '疑似和哪个仓库重复；不是疑似重复时为空',
    merged_into_id BIGINT       NULL COMMENT '已合并到哪个仓库；没有合并时为空',
    created_by     BIGINT       NOT NULL COMMENT '新增的人的用户标识',
    created_at     DATETIME(3)  NOT NULL COMMENT '新增时间，按数据库的时钟',
    updated_by     BIGINT       NOT NULL COMMENT '最后一次变更的人的用户标识',
    updated_at     DATETIME(3)  NOT NULL COMMENT '最后一次变更的时间，按数据库的时钟',
    PRIMARY KEY (warehouse_id) CLUSTERED,
    UNIQUE KEY uk_md_warehouse_code (warehouse_code),
    UNIQUE KEY uk_md_warehouse_city_seq (city_code, city_seq),
    KEY idx_md_warehouse_list (warehouse_code, status, dup_of_id),
    KEY idx_md_warehouse_city (city_code, warehouse_code, status, dup_of_id),
    KEY idx_md_warehouse_province (province_code, warehouse_code, status, dup_of_id),
    KEY idx_md_warehouse_district (district_code, warehouse_code, status, dup_of_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '标准仓库';
