-- 同时有上游和下游身份的账号“现在在哪一端”（T-M0-05，AUTH-02）。
-- 这样的账号一个时刻只在一端，换到另一端要显式调用切换接口；切换以后，旧的一端的接口要马上拒绝。
-- 登录凭据在浏览器手里，旧凭据可以重放，所以“在哪一端”不能放在凭据里，要记在三个有页面接口的应用都读得到的地方。
-- 只有切换过的双身份账号才有行，一个账号一行，按主键读写，不是大表，不用清理。
-- 业务后台（切换接口所在的应用）读写；上游查询服务、下游业务服务只读，表级授权见 deploy/init/tidb/90-table-grants.sql。
CREATE TABLE identity_active_portal (
    enterprise_id BIGINT      NOT NULL COMMENT '企业标识',
    user_id       BIGINT      NOT NULL COMMENT '用户标识',
    side          VARCHAR(16) NOT NULL COMMENT '当前所在的端：UPSTREAM 上游厂家端，DOWNSTREAM 下游钢贸端',
    updated_at    DATETIME(3) NOT NULL COMMENT '最近一次显式切换的时间，按数据库的时钟',
    PRIMARY KEY (enterprise_id, user_id) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '双身份账号当前所在的端';
