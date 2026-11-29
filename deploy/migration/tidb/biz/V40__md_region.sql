-- 行政区划字典（T-M1-04，PRD 05 第 3 节 REGION，需求 10.2：省、市、区县，采用国家行政区划代码）。
-- 主键是 6 位行政区划代码，代码定下来就不变；名称、上级可以在以后用官方文件同步时校正；撤并的代码只停用、不删除，
-- 历史数据和标准仓库仍然指得到它。对上游最细披露到地级，县级只用于仓库地址归属。
-- 全国到县级一共三千多行，不是大表，不分区。只由“同步行政区划”写（业务后台），别的地方只读。
CREATE TABLE md_region (
    region_code    CHAR(6)     NOT NULL COMMENT '行政区划代码，6 位数字',
    name           VARCHAR(64) NOT NULL COMMENT '名称，例如 江苏省、苏州市、市辖区',
    level          TINYINT     NOT NULL COMMENT '层级：1 省级，2 地级，3 县级',
    parent_code    CHAR(6)     NOT NULL DEFAULT '' COMMENT '上级的代码；省级没有上级，是空串',
    status         VARCHAR(16) NOT NULL COMMENT 'ENABLED 启用，DISABLED 停用（撤并后停用，不删除）',
    successor_code CHAR(6)     NULL COMMENT '停用以后并入了哪个代码；没有或不知道时为空',
    sync_id        BIGINT      NOT NULL COMMENT '最后一次改到这一行的同步批次，md_region_sync.sync_id',
    created_at     DATETIME(3) NOT NULL COMMENT '写入时间，按数据库的时钟',
    updated_at     DATETIME(3) NOT NULL COMMENT '最后一次变更的时间，按数据库的时钟',
    PRIMARY KEY (region_code) CLUSTERED,
    KEY idx_md_region_parent (parent_code, region_code),
    KEY idx_md_region_level (level, status, region_code)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '行政区划字典';
