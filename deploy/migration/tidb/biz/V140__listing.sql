-- 下游企业的上架情况（T-M1-11，PRD 04 的 SM-05，PRD 05 的 LISTING）：一家下游企业在名录里的上架状态和上架方式，一家企业一行。
-- 企业第一次选择上架方式（申请上架，或者选“不上架”）时建立；没有行的企业就是“未上架”。
-- 画像的内容不在这里：每确认一次是 listing_profile_version 里的一版，这里只记现行的是哪一版、等待审核的是哪一版。
-- 每一次修改都是带条件的更新（WHERE status = 原状态 AND version = 原版本号），并发时只有一个成功。
-- 不是大表：最多和下游企业一样多。按主键（企业标识）点查；
-- 运营按状态看列表走 (status, status_changed_at, enterprise_id) 索引，键集分页。
CREATE TABLE listing (
    enterprise_id           BIGINT       NOT NULL COMMENT '下游企业的企业标识',
    status                  VARCHAR(16)  NOT NULL COMMENT '上架状态：NOT_LISTED 未上架，PENDING 待审核，LISTED 已上架，DELISTED 已下架',
    version                 BIGINT       NOT NULL COMMENT '版本号，从 1 起，这一行每改一次加 1',
    status_changed_at       DATETIME(3)  NOT NULL COMMENT '进入现在这个状态的时间',
    mode                    VARCHAR(16)  NOT NULL COMMENT '现在的上架方式：REAL_NAME 实名，ANONYMOUS 匿名带编号，DESIGNATED 只对指定厂家可见，NONE 不上架。只有已上架时不是 NONE',
    requested_mode          VARCHAR(16)  NULL     COMMENT '待审核时申请的上架方式；别的状态为空',
    profile_version         INT          NOT NULL COMMENT '现行的画像是第几版；还没有通过过审核时是 0',
    pending_profile_version INT          NULL     COMMENT '随上架申请等待审核的画像是第几版；别的状态为空',
    latest_profile_version  INT          NOT NULL COMMENT '已经用到第几版（下一版的版本号是它加 1）',
    applied_by              BIGINT       NULL     COMMENT '最近一次申请上架的人的用户标识',
    applied_at              DATETIME(3)  NULL     COMMENT '最近一次申请上架的时间',
    review_conclusion       VARCHAR(16)  NULL     COMMENT '最近一次审核的结论：APPROVE 通过，REJECT 不通过',
    review_note             VARCHAR(500) NULL     COMMENT '最近一次审核写的意见，不通过时是原因',
    reviewed_by             BIGINT       NULL     COMMENT '最近一次审核的人的用户标识',
    reviewed_at             DATETIME(3)  NULL     COMMENT '最近一次审核的时间',
    listed_at               DATETIME(3)  NULL     COMMENT '最近一次上架（审核通过）的时间',
    delist_reason           VARCHAR(16)  NULL     COMMENT '最近一次下架的原因：ENTERPRISE 企业改为不上架，OPERATOR 运营下架，EXIT 企业退出板块',
    delist_note             VARCHAR(500) NULL     COMMENT '运营下架时写的原因',
    delisted_at             DATETIME(3)  NULL     COMMENT '最近一次下架的时间',
    created_at              DATETIME(3)  NOT NULL COMMENT '建立时间',
    updated_at              DATETIME(3)  NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (enterprise_id) CLUSTERED,
    KEY idx_listing_status (status, status_changed_at, enterprise_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '下游企业的上架情况';
