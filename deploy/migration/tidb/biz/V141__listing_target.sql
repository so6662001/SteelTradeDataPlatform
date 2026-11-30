-- “只对指定厂家可见”的名单（T-M1-11，DN-02，PRD 05 的 LISTING_TARGET）：一家下游企业指定了哪些购买主体（一个集团是一个购买主体）。
-- 名单整份替换：先把这家企业现有的行都标成不在名单里，再把新名单里的写进来（已有的行改回在名单里），不删行。
-- 名单只在上架方式是“只对指定厂家可见”而且已上架时起作用；待审核时这里是申请的名单。
-- 不是大表：一家企业的名单最多 200 家，用到这种方式的企业是少数。
-- 按企业读名单走主键；数据池以后要按购买主体找“指定了它的企业”，走 (buyer_id, enterprise_id) 索引。
CREATE TABLE listing_target (
    enterprise_id BIGINT      NOT NULL COMMENT '下游企业的企业标识',
    buyer_id      BIGINT      NOT NULL COMMENT '指定的购买主体的标识',
    active        TINYINT     NOT NULL COMMENT '现在在不在名单里：1 在，0 不在（以前指定过，后来去掉了）',
    created_at    DATETIME(3) NOT NULL COMMENT '第一次指定的时间',
    updated_at    DATETIME(3) NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (enterprise_id, buyer_id) CLUSTERED,
    KEY idx_lt_buyer (buyer_id, enterprise_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '只对指定厂家可见的名单';
