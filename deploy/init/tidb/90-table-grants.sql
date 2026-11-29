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

-- 下游企业的板块状态（T-M1-07，SM-04）：开放接入网关每次收数据要先看这家企业的板块状态，已暂停、退出冷静期、已退出的拒收。
-- 只给网关查询这一张表（按企业标识的主键点查，表里只有状态、版本号和几个时间，没有企业名称和信用代码）；企业档案、状态变更事件、购买主体都不给。
-- 改状态只发生在业务后台，sdp_biz 账号对业务库已有库级读写权限，不用再授。别的账号这一批还没有真的去读，先不授。
GRANT SELECT ON sdp_biz.enterprise_downstream_status TO 'sdp_gateway'@'%';
