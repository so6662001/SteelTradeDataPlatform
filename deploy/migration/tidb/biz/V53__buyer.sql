-- 购买主体（T-M1-07，PRD 05 第 1 节的 BUYER）：上游的计费和可见范围都按购买主体算。
-- 一家有上游身份的企业有一个以它为本部的购买主体（uk_buyer_principal）；没有关联企业时是单一企业，有已生效的关联企业时是关联集团。
-- 本部企业被归并进别的购买主体以后，它自己的这一个变成 MERGED，不再算一家；解除归并以后恢复成 ACTIVE，购买主体标识不变。
-- 归并关系在 buyer_member。集团怎么归并还在等业务方确认（D-04），这里只落数据和约束。
-- 不是大表：一家上游企业一行。购买主体标识是雪花，单调递增，但这张表写入很少，不构成写入热点。
CREATE TABLE buyer (
    buyer_id                BIGINT       NOT NULL COMMENT '购买主体标识，雪花',
    buyer_type              VARCHAR(16)  NOT NULL COMMENT '类型：SINGLE 单一企业，GROUP 关联集团',
    name                    VARCHAR(128) NOT NULL COMMENT '名称，取本部企业的名称',
    principal_enterprise_id BIGINT       NOT NULL COMMENT '本部企业的企业标识',
    status                  VARCHAR(16)  NOT NULL COMMENT '状态：ACTIVE 有效，MERGED 已归并进别的购买主体',
    merged_into_buyer_id    BIGINT       NULL     COMMENT '归并进了哪个购买主体，只在 MERGED 时有值',
    version                 BIGINT       NOT NULL COMMENT '版本号，从 1 起，每改一次加 1',
    created_at              DATETIME(3)  NOT NULL COMMENT '建立时间',
    updated_at              DATETIME(3)  NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (buyer_id) CLUSTERED,
    UNIQUE KEY uk_buyer_principal (principal_enterprise_id),
    KEY idx_buyer_status (status, buyer_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '购买主体';
