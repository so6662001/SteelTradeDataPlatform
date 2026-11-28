-- 分析库（StarRocks）的账号。见 docs/dev/architecture.md 第 3.2 节。
-- 可以重复执行：每个账号先删掉再重建。
-- {{...}} 由 deploy/env.sh 换成 env.defaults 或 .env 里的值。
--
-- 只有这两个账号。别的应用没有分析库的账号。
-- 建表、删表由初始化脚本用管理员执行，这两个账号都不能建表和删表。
-- 不在分析库里建指向交易库的外部目录或外部表。

-- sdp-aggregator 用：读、写、导入；ALTER 用于分区整体重建后的替换
DROP USER IF EXISTS 'sdp_fact_writer'@'%';
CREATE USER 'sdp_fact_writer'@'%' IDENTIFIED BY '{{STARROCKS_PW_FACT_WRITER}}';
GRANT SELECT, INSERT, UPDATE, DELETE, ALTER ON ALL TABLES IN DATABASE sdp_fact TO USER 'sdp_fact_writer'@'%';

-- sdp-upstream-api 的引擎模块用：只读
DROP USER IF EXISTS 'sdp_fact_reader'@'%';
CREATE USER 'sdp_fact_reader'@'%' IDENTIFIED BY '{{STARROCKS_PW_FACT_READER}}';
GRANT SELECT ON ALL TABLES IN DATABASE sdp_fact TO USER 'sdp_fact_reader'@'%';
