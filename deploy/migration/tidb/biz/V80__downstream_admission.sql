-- 下游准入申请（T-M1-10，PRD 04 的 SM-03，PRD 05 的 DOWNSTREAM_ADMISSION）：一家企业以下游身份加入板块的申请，一家企业一份。
-- 退回补充、登记意向以后重新提交仍是同一行：申报的内容按最近一次提交覆盖，submit_seq 加 1；
-- 每一次申报的经营大类另存在 downstream_admission_category 里，按 submit_seq 留着。
-- 状态只通过带条件的更新改变（WHERE status = 原状态 AND status_version = 原版本号），并发时只有一个成功。
-- 企业名称是提交时从货袋子企业认证带入的快照：准入通过之前企业在本板块还没有档案（enterprise 表里没有行）。
-- 不是大表：最多和申请过的下游企业一样多。按主键、按企业（唯一键）点查；
-- 运营按状态看列表走 (status, submitted_at, application_id) 索引，键集分页。
CREATE TABLE downstream_admission (
    application_id       BIGINT       NOT NULL COMMENT '申请标识，雪花',
    enterprise_id        BIGINT       NOT NULL COMMENT '申请企业的企业标识。一家企业一份申请',
    enterprise_name      VARCHAR(200) NOT NULL COMMENT '最近一次提交时企业在货袋子认证的名称',
    status               VARCHAR(16)  NOT NULL COMMENT '状态：PENDING 待审核，RETURNED 退回补充，APPROVED 已通过，INTENT 登记意向，DEFERRED 暂缓',
    status_version       BIGINT       NOT NULL COMMENT '状态版本号，从 1 起，每变一次加 1',
    business_form        VARCHAR(16)  NOT NULL COMMENT '企业申报的企业类型：TRADER 贸易、经销企业，PROCESSOR 加工企业，END_USER 终端用户',
    non_steel_only       TINYINT      NOT NULL COMMENT '最近一次提交时是不是只经营非钢材（申报的大类里没有钢材）：1 是，0 不是',
    region_code          VARCHAR(12)  NULL     COMMENT '所在地的行政区划代码，企业申报',
    steel_scale_tier     VARCHAR(32)  NULL     COMMENT '规模档（钢材，按年销量）的档位编码，企业申报',
    non_steel_scale_tier VARCHAR(32)  NULL     COMMENT '规模档（非钢材，按年销售额）的档位编码，企业申报',
    source               VARCHAR(32)  NOT NULL COMMENT '入驻来源：MILL_REFERRAL 厂家带动，AGENT_REFERRAL 一级代理带动，PLATFORM_INVITE 平台运营邀请，SELF_REGISTERED 自主注册。通过时写进企业档案',
    certified_at_submit  TINYINT      NOT NULL COMMENT '最近一次提交时企业认证是不是已通过：1 是，0 不是',
    submit_seq           INT          NOT NULL COMMENT '第几次提交，从 1 起',
    submitted_by         BIGINT       NOT NULL COMMENT '最近一次提交的人的用户标识',
    submitted_by_name    VARCHAR(64)  NOT NULL COMMENT '最近一次提交的人的姓名',
    first_submitted_at   DATETIME(3)  NOT NULL COMMENT '第一次提交的时间',
    submitted_at         DATETIME(3)  NOT NULL COMMENT '最近一次提交的时间',
    conclusion           VARCHAR(16)  NULL     COMMENT '最近一次审核的结论：APPROVE 通过，RETURN 退回补充，REGISTER_INTENT 登记意向，DEFER 暂缓',
    supplement_items     VARCHAR(128) NULL     COMMENT '最近一次退回补充时要补充的内容，编码用逗号分开',
    review_note          VARCHAR(500) NULL     COMMENT '最近一次审核写的说明',
    reviewed_by          BIGINT       NULL     COMMENT '最近一次审核的人的用户标识',
    reviewed_at          DATETIME(3)  NULL     COMMENT '最近一次审核的时间',
    scope_noticed_at     DATETIME(3)  NULL     COMMENT '登记意向以后最近一次通知“受理范围扩大，可以接入”的时间',
    created_at           DATETIME(3)  NOT NULL COMMENT '建立时间',
    updated_at           DATETIME(3)  NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (application_id) CLUSTERED,
    UNIQUE KEY uk_da_enterprise (enterprise_id),
    KEY idx_da_status_submitted (status, submitted_at, application_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '下游准入申请';
