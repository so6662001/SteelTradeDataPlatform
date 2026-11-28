-- 交易库（TiDB）的账号和库级授权。见 docs/dev/architecture.md 第 3.2 节。
-- 可以重复执行：每个账号先删掉再重建，账号的权限就是这份清单，不会留下以前多给的权限。
-- {{...}} 由 deploy/env.sh 换成 env.defaults 或 .env 里的值。
--
-- 这里只有库级授权。第 3.2 节里按表区分的部分（例如网关只读应用、规则、设置、企业状态这几张表），
-- 要等表建出来才能授权，写在 90-table-grants.sql，在迁移之后执行。表级授权没写之前，一律不给。
--
-- 审计库对所有账号只允许追加：不授予 UPDATE 和 DELETE。

-- sdp-open-gateway：业务库只读其中几张表（表级，见 90-table-grants.sql）；其余库没有权限
DROP USER IF EXISTS 'sdp_gateway'@'%';
CREATE USER 'sdp_gateway'@'%' IDENTIFIED BY '{{TIDB_PW_GATEWAY}}';

-- sdp-processor：明细库读写；审计库追加；业务库读主数据和映射（表级，见 90-table-grants.sql）
DROP USER IF EXISTS 'sdp_processor'@'%';
CREATE USER 'sdp_processor'@'%' IDENTIFIED BY '{{TIDB_PW_PROCESSOR}}';
GRANT SELECT, INSERT, UPDATE, DELETE ON sdp_detail.* TO 'sdp_processor'@'%';
GRANT INSERT ON sdp_audit.* TO 'sdp_processor'@'%';

-- sdp-aggregator：业务库只读；明细库只读（待重算清单可写是表级，见 90-table-grants.sql）；数据池结果库读写；审计库追加
DROP USER IF EXISTS 'sdp_aggregator'@'%';
CREATE USER 'sdp_aggregator'@'%' IDENTIFIED BY '{{TIDB_PW_AGGREGATOR}}';
GRANT SELECT ON sdp_biz.* TO 'sdp_aggregator'@'%';
GRANT SELECT ON sdp_detail.* TO 'sdp_aggregator'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON sdp_pool.* TO 'sdp_aggregator'@'%';
GRANT INSERT ON sdp_audit.* TO 'sdp_aggregator'@'%';

-- sdp-upstream-api：数据池结果库只读；审计库追加；业务库读写自己的表、读资格、订阅、池成员（表级，见 90-table-grants.sql）
-- 对明细库没有任何权限，这是必须卡住的边界
DROP USER IF EXISTS 'sdp_upstream'@'%';
CREATE USER 'sdp_upstream'@'%' IDENTIFIED BY '{{TIDB_PW_UPSTREAM}}';
GRANT SELECT ON sdp_pool.* TO 'sdp_upstream'@'%';
GRANT INSERT ON sdp_audit.* TO 'sdp_upstream'@'%';

-- sdp-downstream-api：明细库只读；审计库追加；业务库读写自己的表（表级，见 90-table-grants.sql）
DROP USER IF EXISTS 'sdp_downstream'@'%';
CREATE USER 'sdp_downstream'@'%' IDENTIFIED BY '{{TIDB_PW_DOWNSTREAM}}';
GRANT SELECT ON sdp_detail.* TO 'sdp_downstream'@'%';
GRANT INSERT ON sdp_audit.* TO 'sdp_downstream'@'%';

-- sdp-biz-api：业务库读写；审计库读和追加
-- 对明细库、数据池结果库没有任何权限，这是必须卡住的边界
DROP USER IF EXISTS 'sdp_biz'@'%';
CREATE USER 'sdp_biz'@'%' IDENTIFIED BY '{{TIDB_PW_BIZ}}';
GRANT SELECT, INSERT, UPDATE, DELETE ON sdp_biz.* TO 'sdp_biz'@'%';
GRANT SELECT, INSERT ON sdp_audit.* TO 'sdp_biz'@'%';

-- 数据库迁移专用：只有它能建表、改表。应用运行时不用这个账号
DROP USER IF EXISTS 'sdp_migrator'@'%';
CREATE USER 'sdp_migrator'@'%' IDENTIFIED BY '{{TIDB_PW_MIGRATOR}}';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX ON sdp_biz.*    TO 'sdp_migrator'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX ON sdp_audit.*  TO 'sdp_migrator'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX ON sdp_detail.* TO 'sdp_migrator'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX ON sdp_pool.*   TO 'sdp_migrator'@'%';

-- XXL-Job 专用：只能访问它自己的调度库
DROP USER IF EXISTS 'xxl_job'@'%';
CREATE USER 'xxl_job'@'%' IDENTIFIED BY '{{TIDB_PW_XXL_JOB}}';
GRANT SELECT, INSERT, UPDATE, DELETE ON xxl_job.* TO 'xxl_job'@'%';
