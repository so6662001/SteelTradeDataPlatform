-- 经营大类申报核对的结果和跟进（T-M1-11，DQ-28，PG-O05 的“申报核对”页签）：申报的经营大类和上传的数据对不上的企业，一家一行。
-- 核对任务每次把最新的结果写进来（有上传数据以后才启用）；运营在这里提醒企业、记录企业的说明。
-- 只做内部核对和提醒，不对上游展示，平台不代企业改申报。分布里只有各大类的占比，没有数量和金额。
-- 不是大表：只有对不上的企业才有行。按主键点查；运营按跟进状态看列表走 (status, enterprise_id) 索引，键集分页。
CREATE TABLE listing_declaration_check (
    enterprise_id       BIGINT        NOT NULL COMMENT '下游企业的企业标识',
    status              VARCHAR(16)   NOT NULL COMMENT '跟进状态：FOLLOW_UP 待跟进，REMINDED 已提醒，CORRECTED 企业已更正，EXPLAINED 已说明',
    version             BIGINT        NOT NULL COMMENT '版本号，从 1 起，这一行每改一次加 1',
    months              INT           NOT NULL COMMENT '最近一次核对时已经连续几个月不符',
    share_percent       INT           NOT NULL COMMENT '最近一次核对用的占比阈值（百分比）',
    declared_codes      VARCHAR(2000) NOT NULL COMMENT '核对时企业申报的经营大类的编码，逗号分开',
    no_data_codes       VARCHAR(2000) NULL     COMMENT '申报了但这几个月一直没有数据的大类，逗号分开；没有时为空',
    undeclared_codes    VARCHAR(2000) NULL     COMMENT '没有申报但这几个月每个月的占比都达到阈值的大类，逗号分开；没有时为空',
    distribution        VARCHAR(4000) NOT NULL COMMENT '这几个月上传数据的大类分布：大类编码=占比，逗号分开，占比是这几个月里最低那个月的百分比（一位小数），高的在前',
    remind_count        INT           NOT NULL COMMENT '提醒过几次',
    last_reminded_at    DATETIME(3)   NULL     COMMENT '最近一次提醒的时间',
    last_remind_channel VARCHAR(64)   NULL     COMMENT '最近一次提醒的方式，可以不止一种，逗号分开：SITE_MESSAGE 站内信，SMS 短信，PHONE 电话回访',
    note                VARCHAR(500)  NULL     COMMENT '最近一次记录的说明或提醒的附言',
    noted_by            BIGINT        NULL     COMMENT '最近一次提醒或记录说明的人的用户标识',
    noted_at            DATETIME(3)   NULL     COMMENT '最近一次提醒或记录说明的时间',
    checked_at          DATETIME(3)   NOT NULL COMMENT '最近一次核对的时间',
    created_at          DATETIME(3)   NOT NULL COMMENT '建立时间',
    updated_at          DATETIME(3)   NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (enterprise_id) CLUSTERED,
    KEY idx_ldc_status (status, enterprise_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '经营大类申报核对的结果和跟进';
