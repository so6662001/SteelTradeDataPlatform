-- 地区与标准仓库的变更日志（T-M1-04，MD-01 的变更日志，PG-O08“变更日志”区块：时间、操作人、对象、变更内容、影响评估）。
-- 和变更在同一个事务里写，给页面看；谁在什么时候做了什么的留痕以审计库为准，这里不替代审计。
-- 只有地区同步和仓库的新增、修改、启用、停用、合并会写，不是大表，不分区。
CREATE TABLE md_region_change_log (
    log_id        BIGINT       NOT NULL COMMENT '雪花标识，按它倒序就是按时间倒序',
    object_type   VARCHAR(16)  NOT NULL COMMENT 'REGION 行政区划，WAREHOUSE 标准仓库',
    object_id     VARCHAR(32)  NOT NULL COMMENT '对象标识：仓库标识，或者同步批次标识',
    object_name   VARCHAR(64)  NOT NULL COMMENT '对象名称：仓库名称，或者“行政区划”',
    action        VARCHAR(16)  NOT NULL COMMENT 'CREATE 新增，UPDATE 修改，ENABLE 启用，DISABLE 停用，MERGE 合并，SYNC 同步',
    content       VARCHAR(500) NOT NULL COMMENT '变更内容，给人看的一句话',
    impact        VARCHAR(200) NULL COMMENT '影响评估，给人看的一句话；没有时为空',
    operator_id   BIGINT       NOT NULL COMMENT '操作人的用户标识',
    operator_name VARCHAR(64)  NOT NULL COMMENT '操作人的姓名',
    occurred_at   DATETIME(3)  NOT NULL COMMENT '发生时间，按数据库的时钟',
    PRIMARY KEY (log_id) CLUSTERED,
    KEY idx_md_region_change_log_object (object_type, object_id, log_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '地区与标准仓库的变更日志';
