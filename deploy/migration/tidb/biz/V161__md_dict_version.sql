-- 字典的现行版本号（T-M1-05）。每种字典一行；字典接口（T-M1-06）拿它回答“这个版本之后有没有变”。
-- dict_type 和字典接口地址里的类型一样：category、material、mill、region、enum、dimension-templates、bands、units、
-- dimension-values。version_seq 只增不减，比较新旧用它；version_label 是给 ERP 看的写法：年.月.当月第几版。
-- 主数据变更生效的同一个事务里加一；先 UPDATE 这一行，同一种字典的两次变更靠行锁排队。
-- 小表：九行，不分区。别的应用要读，先给它的数据库账号表级只读授权。
CREATE TABLE md_dict_version (
    dict_type           VARCHAR(32)   NOT NULL COMMENT '字典类型，见表头',
    version_seq         BIGINT        NOT NULL COMMENT '版本序号，从 1 起，每变一次加一',
    version_label       VARCHAR(16)   NOT NULL COMMENT '给 ERP 看的版本号：年.月.当月第几版，例如 2026.11.02',
    change_ref          VARCHAR(64)       NULL COMMENT '这一版是哪张变更单带来的；初始版本为空',
    changed_at          DATETIME(3)   NOT NULL COMMENT '这一版开始的时间',
    PRIMARY KEY (dict_type) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '字典的现行版本号';
