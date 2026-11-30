-- 字典版本记录（T-M1-05）。字典每变一次记一行，旧版本号一直留着：哪一版、什么时候开始、哪张变更单带来的。
-- 小表：一年几百行，不分区。只追加，不改不删。
CREATE TABLE md_dict_version_log (
    dict_type           VARCHAR(32)   NOT NULL COMMENT '字典类型，同 md_dict_version',
    version_seq         BIGINT        NOT NULL COMMENT '版本序号',
    version_label       VARCHAR(16)   NOT NULL COMMENT '给 ERP 看的版本号',
    change_ref          VARCHAR(64)       NULL COMMENT '哪张变更单带来的；初始版本为空',
    changed_at          DATETIME(3)   NOT NULL COMMENT '这一版开始的时间',
    PRIMARY KEY (dict_type, version_seq) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '字典版本记录';
