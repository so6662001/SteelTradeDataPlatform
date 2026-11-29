-- 一次行政区划同步里每个代码的变化（T-M1-04，PG-O08“区划变更记录”：历次撤并、更名，历史代码保留去向）。
-- 一个代码在一批里可以有几种变化（例如既更名又改了上级），一种变化一行。初始数据那一批没有明细行。
-- 行数等于历年区划调整的条数，不是大表。
CREATE TABLE md_region_sync_item (
    sync_id         BIGINT      NOT NULL COMMENT '批次标识',
    region_code     CHAR(6)     NOT NULL COMMENT '行政区划代码',
    change_type     VARCHAR(16) NOT NULL COMMENT 'ADDED 新增，RENAMED 更名，MOVED 改了上级，DISABLED 停用，REENABLED 重新启用',
    level           TINYINT     NOT NULL COMMENT '层级：1 省级，2 地级，3 县级',
    old_name        VARCHAR(64) NULL COMMENT '变化之前的名称；新增的没有',
    new_name        VARCHAR(64) NULL COMMENT '变化之后的名称；停用的和之前一样',
    old_parent_code CHAR(6)     NULL COMMENT '变化之前的上级代码',
    new_parent_code CHAR(6)     NULL COMMENT '变化之后的上级代码',
    successor_code  CHAR(6)     NULL COMMENT '停用时并入了哪个代码；没有或不知道时为空',
    PRIMARY KEY (sync_id, region_code, change_type) CLUSTERED,
    KEY idx_md_region_sync_item_code (region_code, sync_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '行政区划同步的逐条变化';
