-- 种子数据：《数据授权协议》的一个现行版本（T-M1-10）。
--
-- 只给测试环境用，不是迁移脚本，生产环境不执行。
-- 下游企业确认协议时确认的是“现行版本”，一个版本都没有就没法确认，也就走不完准入。测试环境先放一个版本 V1.0；
-- 正文地址和摘要留空，协议的正式文本、版本号和生效时间等业务方给出以后由平台登记（登记的后台功能不在 T-M1-10 里）。
--
-- 用法（库名在命令行里给，脚本里的表名不带库名）：
--   cd deploy && bash -c '. ./lib.sh; load_env; tidb_root sdp_biz < seed/tidb/20-agreement.sql'
-- 要在迁移（V82 建表）之后执行。可以重复执行：已经有这个版本就不动。

INSERT IGNORE INTO agreement_version
    (agreement_type, version, title, content_url, content_sha256, effective_at, created_at)
VALUES
    ('DATA_AUTHORIZATION', 'V1.0', '数据授权协议', NULL, NULL, '2026-01-05 10:00:00.000', '2026-01-05 10:00:00.000');
