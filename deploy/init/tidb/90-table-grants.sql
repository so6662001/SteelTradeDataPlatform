-- 交易库（TiDB）的表级授权。见 docs/dev/architecture.md 第 3.2 节。
-- 在迁移之后执行（表要先建出来），由 deploy/env.sh 用管理员执行。可以重复执行。
-- 账号在 02-accounts.sql 里每次都是先删再建，所以这里只写授予，不用写收回。
--
-- 写法约定：一条 GRANT 写在一行里，对象写成 库名.表名。
-- deploy/env.sh check 会把每个应用账号实际的授权和 02-accounts.sql、本文件逐条对照，多一条少一条都报失败；
-- 后端的 SdpAppMatrixTest 也读这个文件，检查授权没有超出代码规则允许的库。
--
-- 只授业务确实需要的表和操作，不为了方便整库授权。审计库不在这里授任何权限。

-- 雪花标识的机器号租约表：六个应用都要占用和续租机器号。只给查询、插入、更新，不给删除。
-- sdp_biz 账号对业务库已有库级读写权限，不用再授。
GRANT SELECT, INSERT, UPDATE ON sdp_biz.sys_worker_lease TO 'sdp_gateway'@'%';
GRANT SELECT, INSERT, UPDATE ON sdp_biz.sys_worker_lease TO 'sdp_processor'@'%';
GRANT SELECT, INSERT, UPDATE ON sdp_biz.sys_worker_lease TO 'sdp_aggregator'@'%';
GRANT SELECT, INSERT, UPDATE ON sdp_biz.sys_worker_lease TO 'sdp_upstream'@'%';
GRANT SELECT, INSERT, UPDATE ON sdp_biz.sys_worker_lease TO 'sdp_downstream'@'%';

-- 双身份账号当前所在的端（T-M0-05）：上游查询服务、下游业务服务每个请求要读它来判断登录的人在哪一端，只给查询。
-- 写入只发生在业务后台的切换身份接口，sdp_biz 账号对业务库已有库级读写权限，不用再授。
GRANT SELECT ON sdp_biz.identity_active_portal TO 'sdp_upstream'@'%';
GRANT SELECT ON sdp_biz.identity_active_portal TO 'sdp_downstream'@'%';

-- 平台参数此刻生效的取值（T-M0-12 参数中心）：网关和数据处理要读接入参数，上游查询服务要读披露和价格参数，
-- 下游业务服务要读报送达标、无库存经营标记这些参数，只给查询。表里是平台自己定的参数，不是任何一家企业的数据。
-- 参数的变更单（param_change）和规则型变更的内容（param_rule_effective）不授给这四个账号：
-- 变更的提交、复核、生效只在业务后台做（sdp_biz 账号对业务库已有库级读写权限）；聚合服务的账号对业务库整库只读，不用再授。
GRANT SELECT ON sdp_biz.param_effective TO 'sdp_gateway'@'%';
GRANT SELECT ON sdp_biz.param_effective TO 'sdp_processor'@'%';
GRANT SELECT ON sdp_biz.param_effective TO 'sdp_upstream'@'%';
GRANT SELECT ON sdp_biz.param_effective TO 'sdp_downstream'@'%';
