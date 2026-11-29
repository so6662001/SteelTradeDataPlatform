-- 企业板块档案（T-M1-07，PRD 05 第 1 节的 ENTERPRISE）：一家企业在本板块的档案，一家企业一行。
-- 企业标识直接用货袋子的企业标识，登录态和各业务表里的 enterprise_id 就是它，本板块不另外发号；
-- 所以主键唯一就保证了“一家货袋子企业只有一份档案”，统一社会信用代码另有唯一键。
-- 企业名称、统一社会信用代码、认证通过时间是建档时从货袋子的企业认证带过来的副本，认证本身在货袋子办理。
-- 一家企业可以同时有上游和下游两种身份：一份档案，两个身份各一列。企业类型由运营认定，没有认定之前是 UNDETERMINED。
-- 不是大表：一家企业一行，几万到几十万行，不分区。按主键读；列表按主键做键集分页；按名称找走名称索引的前缀范围。
CREATE TABLE enterprise (
    enterprise_id       BIGINT       NOT NULL COMMENT '企业标识，取自货袋子',
    name                VARCHAR(128) NOT NULL COMMENT '企业名称，取自货袋子的企业认证',
    credit_code         VARCHAR(18)  NOT NULL COMMENT '统一社会信用代码，取自货袋子的企业认证',
    upstream_identity   TINYINT      NOT NULL COMMENT '有没有上游身份：1 有，0 没有',
    downstream_identity TINYINT      NOT NULL COMMENT '有没有下游身份：1 有，0 没有',
    enterprise_type     VARCHAR(24)  NOT NULL COMMENT '企业类型：UNDETERMINED 尚未认定，MANUFACTURER 生产厂家，AFFILIATED_TRADER 厂家关联贸易公司，TRADER 贸易企业',
    source              VARCHAR(24)  NULL     COMMENT '入驻来源：MILL_REFERRAL 厂家带动，AGENT_REFERRAL 一级代理带动，PLATFORM_INVITE 平台运营邀请，SELF_REGISTERED 自主注册；没有记录时为空',
    joined_at           DATETIME(3)  NOT NULL COMMENT '入驻时间：第一次在本板块取得身份的时间',
    certified_at        DATETIME(3)  NOT NULL COMMENT '货袋子企业认证通过的时间，建档时带过来',
    cert_synced_at      DATETIME(3)  NOT NULL COMMENT '名称和统一社会信用代码最近一次从货袋子取回的时间',
    profile_version     BIGINT       NOT NULL COMMENT '档案版本号，从 1 起，每改一次加 1；更新时带着它做条件，两个人同时改只有一个成功',
    created_at          DATETIME(3)  NOT NULL COMMENT '建档时间',
    updated_at          DATETIME(3)  NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (enterprise_id) CLUSTERED,
    UNIQUE KEY uk_enterprise_credit_code (credit_code),
    KEY idx_enterprise_name (name)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '企业板块档案';
