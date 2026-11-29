-- 行政区划的同步批次（T-M1-04，PG-O08“同步行政区划”“区划变更记录”）。
-- 初始数据算第 1 批；以后每用一份官方清单比对并生效一次，加一行。最新的一行就是字典现在的版本。
-- sync_seq 从 1 起连续，有唯一键：两个人同时生效时，后到的那个撞唯一键，整批不生效。
-- 一年几行，不是大表。
CREATE TABLE md_region_sync (
    sync_id         BIGINT       NOT NULL COMMENT '批次标识。初始数据是 1，以后的是雪花标识',
    sync_seq        INT          NOT NULL COMMENT '第几批，从 1 起连续',
    version         VARCHAR(32)  NOT NULL COMMENT '版本标签，给人看的，例如 2025',
    origin          VARCHAR(16)  NOT NULL COMMENT 'SEED 初始数据（没有对照官方文件核对过），IMPORT 用官方清单同步',
    source_note     VARCHAR(200) NOT NULL COMMENT '数据来源的说明',
    added_count     INT          NOT NULL COMMENT '这一批新增的代码数',
    renamed_count   INT          NOT NULL COMMENT '这一批更名的代码数',
    moved_count     INT          NOT NULL COMMENT '这一批改了上级的代码数',
    disabled_count  INT          NOT NULL COMMENT '这一批停用的代码数',
    reenabled_count INT          NOT NULL COMMENT '这一批重新启用的代码数',
    operator_id     BIGINT       NOT NULL COMMENT '操作人的用户标识；初始数据是 0',
    operator_name   VARCHAR(64)  NOT NULL COMMENT '操作人的姓名',
    applied_at      DATETIME(3)  NOT NULL COMMENT '生效时间，按数据库的时钟',
    PRIMARY KEY (sync_id) CLUSTERED,
    UNIQUE KEY uk_md_region_sync_seq (sync_seq)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '行政区划的同步批次';
