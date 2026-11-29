-- 参数与规则的变更单（T-M0-12 参数中心与双人复核）。一行是一次变更；生效过的行同时就是这个对象的一个历史版本。
-- 状态和转换照 PRD 04 的 SM-26：IN_REVIEW 待复核，PENDING_EFFECTIVE 待生效，EFFECTIVE 已生效，
-- REJECTED 已驳回，WITHDRAWN 已撤回，SUPERSEDED 已被取代。状态只用带条件的更新来改（WHERE status = 原状态）。
-- in_flight_key 只在待复核、待生效时有值（变更类型:对象键），别的状态是 NULL；它上面的唯一索引保证
-- 同一个对象同时只有一条在途的变更（唯一索引不管 NULL，结束了的变更不占位）。
-- 内容（before_value、after_value）是平台自己定的参数和规则，不是任何一家企业的经营数据。
-- 小表：一年几百行，不分区，主键是雪花标识。只有业务后台读写（sdp_biz 的库级权限），不授权给别的应用账号。
CREATE TABLE param_change (
    change_id           BIGINT        NOT NULL COMMENT '变更标识（雪花）',
    change_no           VARCHAR(40)   NOT NULL COMMENT '申请编号，给人看的：前缀-日期-当日序号，例如 CHG-20261123-01',
    param_type          VARCHAR(32)   NOT NULL COMMENT '变更类型编码，例如 PLATFORM_PARAM',
    object_key          VARCHAR(64)   NOT NULL COMMENT '变更的对象：参数编码，或者规则型变更自己定的对象键',
    object_name         VARCHAR(128)  NOT NULL COMMENT '提交时对象的名称',
    before_value        TEXT              NULL COMMENT '提交时现行的内容；之前没有内容的为空',
    after_value         TEXT          NOT NULL COMMENT '变更后的内容',
    before_label        VARCHAR(512)      NULL COMMENT '提交时现行的内容，给人看的写法',
    after_label         VARCHAR(512)  NOT NULL COMMENT '变更后的内容，给人看的写法',
    direction           VARCHAR(16)   NOT NULL COMMENT '方向：LOOSEN 放宽，TIGHTEN 收紧，ADJUST 调整',
    reason              VARCHAR(512)  NOT NULL COMMENT '变更原因',
    effective_mode      VARCHAR(16)   NOT NULL COMMENT '生效方式：AT_TIME 指定时间，ON_APPROVAL 复核通过后即生效',
    effective_at        DATETIME(3)       NULL COMMENT '生效时间；复核通过后即生效的在复核之前为空',
    announce_days       INT           NOT NULL COMMENT '提前公告的天数，0 是不要求提前天数',
    review_required     TINYINT       NOT NULL COMMENT '是否须双人复核：1 是，0 否',
    status              VARCHAR(20)   NOT NULL COMMENT '状态，见表头',
    version_no          INT               NULL COMMENT '生效时得到的版本号，同一个对象从 1 起连续；没有生效过的为空',
    in_flight_key       VARCHAR(100)      NULL COMMENT '在途时是 变更类型:对象键，别的状态为空',
    submitter_id        BIGINT        NOT NULL COMMENT '提交人的用户标识',
    submitter_account   VARCHAR(64)   NOT NULL COMMENT '提交人的账号',
    submitter_name      VARCHAR(64)   NOT NULL COMMENT '提交人的姓名',
    submitted_at        DATETIME(3)   NOT NULL COMMENT '提交时间',
    reviewer_id         BIGINT            NULL COMMENT '复核人的用户标识',
    reviewer_account    VARCHAR(64)       NULL COMMENT '复核人的账号',
    reviewer_name       VARCHAR(64)       NULL COMMENT '复核人的姓名',
    reviewed_at         DATETIME(3)       NULL COMMENT '复核时间',
    review_comment      VARCHAR(512)      NULL COMMENT '复核意见；驳回时必有',
    withdrawn_by_id     BIGINT            NULL COMMENT '撤回或撤销的人的用户标识',
    withdrawn_by_account VARCHAR(64)      NULL COMMENT '撤回或撤销的人的账号',
    withdrawn_by_name   VARCHAR(64)       NULL COMMENT '撤回或撤销的人的姓名',
    withdrawn_at        DATETIME(3)       NULL COMMENT '撤回或撤销的时间',
    withdraw_reason     VARCHAR(512)      NULL COMMENT '生效前撤销的原因',
    activated_at        DATETIME(3)       NULL COMMENT '实际生效的时刻',
    superseded_at       DATETIME(3)       NULL COMMENT '被新版本取代的时刻',
    superseded_by       BIGINT            NULL COMMENT '取代它的那条变更的标识',
    created_at          DATETIME(3)   NOT NULL COMMENT '这一行的写入时间',
    updated_at          DATETIME(3)   NOT NULL COMMENT '这一行最后一次更新的时间',
    PRIMARY KEY (change_id) CLUSTERED,
    UNIQUE KEY uk_param_change_no (change_no),
    UNIQUE KEY uk_param_change_in_flight (in_flight_key),
    KEY idx_param_change_object (param_type, object_key, change_id),
    KEY idx_param_change_status (status, change_id, param_type),
    KEY idx_param_change_submitter (submitter_id, change_id, param_type)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '参数与规则的变更单（SM-26）';
