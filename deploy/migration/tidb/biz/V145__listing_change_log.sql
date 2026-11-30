-- 上架状态、上架方式、企业画像的变更记录（T-M1-11，PG-D08 的“变更记录”）：每变一次写一行，只插入不修改不删除。
-- 也是本模块领域事件的持久记录：数据池（M3）要知道某家企业的上架情况变过，可以按企业从这里重读。
-- 不是大表：一家企业一年几行。按企业看记录走主键，新的在前，键集分页。
CREATE TABLE listing_change_log (
    enterprise_id   BIGINT        NOT NULL COMMENT '下游企业的企业标识',
    change_id       BIGINT        NOT NULL COMMENT '变更标识，雪花，按时间递增',
    change_type     VARCHAR(16)   NOT NULL COMMENT '类型：STATUS 上架状态，MODE 上架方式，PROFILE 企业画像',
    transition      VARCHAR(16)   NULL     COMMENT 'SM-05 的哪一条转换：APPLY、APPROVE、REJECT、CHANGE、DELIST、REAPPLY；没有走转换时为空（未上架时选“不上架”）',
    from_status     VARCHAR(16)   NOT NULL COMMENT '变更前的上架状态',
    to_status       VARCHAR(16)   NOT NULL COMMENT '变更后的上架状态',
    mode            VARCHAR(16)   NOT NULL COMMENT '变更后的上架方式',
    profile_version INT           NULL     COMMENT '涉及的画像是第几版；不涉及画像时为空',
    summary         VARCHAR(1000) NOT NULL COMMENT '变更的内容，给人看的',
    effective_at    DATETIME(3)   NULL     COMMENT '对厂家什么时候生效；等审核的为空',
    actor_type      VARCHAR(16)   NOT NULL COMMENT '谁做的：ENTERPRISE 企业，OPERATOR 平台运营，SYSTEM 系统',
    actor_user_id   BIGINT        NULL     COMMENT '操作人的用户标识；系统做的为空',
    actor_name      VARCHAR(64)   NULL     COMMENT '操作人的姓名；系统做的为空',
    occurred_at     DATETIME(3)   NOT NULL COMMENT '发生的时间',
    PRIMARY KEY (enterprise_id, change_id) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '上架状态、上架方式、企业画像的变更记录';
