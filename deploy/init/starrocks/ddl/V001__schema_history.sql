-- 分析库建表脚本的版本记录表。deploy/starrocks-ddl.sh 每执行完一个脚本，在这里记一行。
-- 副本数、分桶数按环境取值（deploy/env.defaults），不写死。
CREATE TABLE IF NOT EXISTS sdp_fact.schema_history (
    version     INT          NOT NULL COMMENT '版本号，文件名 V 后面的数字',
    script      VARCHAR(255) NOT NULL COMMENT '脚本文件名',
    checksum    VARCHAR(64)  NOT NULL COMMENT '脚本内容的 SHA-256',
    executed_at DATETIME     NOT NULL COMMENT '执行时间'
)
PRIMARY KEY (version)
DISTRIBUTED BY HASH (version) BUCKETS {{STARROCKS_BUCKETS_TINY}}
PROPERTIES ('replication_num' = '{{STARROCKS_REPLICATION_NUM}}');
