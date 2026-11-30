-- 材质牌号、生产厂家与品牌的变更日志（T-M1-03，MD-01 的变更日志，PG-O07“主数据变更日志”：时间、操作人、对象、变更内容、影响评估）。
-- 只记已经生效的变更，和变更在同一个事务里写，给页面看；留痕以审计库为准，这里不替代审计。
-- change_ref 是变更单号：这些改动要走主数据变更流程（SM-25，T-M1-05），生效时把单号带进来。
-- 只有一种查法：按 log_id 从新到旧翻页，走主键，所以没有别的索引。不是大表，不分区。
CREATE TABLE md_material_change_log (
    log_id        BIGINT       NOT NULL COMMENT '雪花标识，按它倒序就是按时间倒序',
    object_type   VARCHAR(16)  NOT NULL COMMENT 'GRADE 材质牌号，MILL 生产厂家，BRAND 品牌',
    object_id     VARCHAR(32)  NOT NULL COMMENT '对象标识：牌号标识、生产厂家标识或品牌标识',
    object_name   VARCHAR(64)  NOT NULL COMMENT '对象名称',
    action        VARCHAR(16)  NOT NULL COMMENT 'CREATE 新增，UPDATE 修改，ENABLE 启用，DISABLE 停用，ALIAS 保存别名，LINK 关联企业，UNLINK 解除关联',
    content       VARCHAR(500) NOT NULL COMMENT '变更内容，给人看的一句话',
    impact        VARCHAR(200) NULL COMMENT '影响评估，给人看的一句话；没有时为空',
    change_ref    VARCHAR(64)  NULL COMMENT '变更单号；没有时为空',
    operator_id   BIGINT       NOT NULL COMMENT '提交这次变更的人的用户标识',
    operator_name VARCHAR(64)  NOT NULL COMMENT '提交这次变更的人的姓名',
    occurred_at   DATETIME(3)  NOT NULL COMMENT '生效时间，按数据库的时钟',
    PRIMARY KEY (log_id) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '材质牌号、生产厂家与品牌的变更日志';
