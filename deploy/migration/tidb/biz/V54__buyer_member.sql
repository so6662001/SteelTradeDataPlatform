-- 集团归并关系（T-M1-07，AUTH-03）：哪家关联企业归并在哪个购买主体下面。本部企业不在这张表里，记在 buyer.principal_enterprise_id。
-- 一条关系从登记（待复核）到生效再到解除，一直是同一行；解除以后再登记是新的一行，旧的留作历史。
-- “一家企业同一时间只能归并在一个购买主体下”靠 uk_bm_enterprise_open 保证：待复核和已生效的行 open_marker 是 1，
-- 结束了的行是空（唯一键不管空值），所以同一家企业最多只有一行没结束的关系。
-- 不是大表。按企业找走唯一键，按购买主体找成员走 (buyer_id, status) 索引。
CREATE TABLE buyer_member (
    member_id     BIGINT       NOT NULL COMMENT '关系标识，雪花',
    buyer_id      BIGINT       NOT NULL COMMENT '归并到哪个购买主体',
    enterprise_id BIGINT       NOT NULL COMMENT '被归并的关联企业',
    member_role   VARCHAR(24)  NOT NULL COMMENT '角色：AFFILIATED_TRADER 关联贸易公司，AFFILIATED_MILL 关联生产企业',
    basis         VARCHAR(24)  NOT NULL COMMENT '关联依据：EQUITY 工商登记的股权关系，SAME_CONTROLLER 同一实际控制人，SELF_DECLARED 企业自行申报并提供证明，CONTRACT_CONTROL 协议控制',
    note          VARCHAR(512) NULL     COMMENT '说明',
    status        VARCHAR(16)  NOT NULL COMMENT '状态：PENDING_REVIEW 待复核，ACTIVE 已生效，REJECTED 复核不通过，REMOVED 已解除',
    open_marker   TINYINT      NULL     COMMENT '待复核、已生效时是 1，复核不通过、已解除时是空',
    registered_by BIGINT       NOT NULL COMMENT '登记人的用户标识',
    registered_at DATETIME(3)  NOT NULL COMMENT '登记时间',
    reviewed_by   BIGINT       NULL     COMMENT '复核人的用户标识',
    reviewed_at   DATETIME(3)  NULL     COMMENT '复核时间',
    ended_by      BIGINT       NULL     COMMENT '解除人的用户标识',
    ended_at      DATETIME(3)  NULL     COMMENT '解除时间',
    end_reason    VARCHAR(512) NULL     COMMENT '解除的依据',
    updated_at    DATETIME(3)  NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (member_id) CLUSTERED,
    UNIQUE KEY uk_bm_enterprise_open (enterprise_id, open_marker),
    KEY idx_bm_buyer (buyer_id, status)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '集团归并关系';
