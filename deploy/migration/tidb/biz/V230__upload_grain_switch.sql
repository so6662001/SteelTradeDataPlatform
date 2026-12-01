-- 上传粒度切换（T-M2-03；PRD 05 的 UPLOAD_SETTING 里“粒度的变更留记录”，状态机 SM-10）。
-- 一行是一家企业在一个环境里的一个来源系统的一次切换。没有切换过的来源系统没有行，粒度是行级。
-- 小表：同一个来源系统每个自然月能提交的次数有上限（平台参数，默认一次），一家企业一年几十行。
-- 某个业务日期用哪种粒度只看日期：没有取消、生效业务日期不晚于那一天的最后一条的 to_grain（uk_upload_grain_switch_pending 的前三列定位到来源系统）；
-- 页面按企业和环境列出、按标识倒着翻页（idx_upload_grain_switch_list）；到生效业务日期的任务按状态和日期找（idx_upload_grain_switch_due）。
CREATE TABLE upload_grain_switch (
    switch_id         BIGINT      NOT NULL COMMENT '切换的内部标识（雪花）',
    enterprise_id     BIGINT      NOT NULL COMMENT '所属企业',
    env               VARCHAR(16) NOT NULL COMMENT '环境：PROD 正式环境、SANDBOX 沙箱环境',
    source_system     VARCHAR(32) NOT NULL COMMENT '来源系统编码，例如 SRC-HQ',
    from_grain        VARCHAR(16) NOT NULL COMMENT '切换前的粒度：LINE 行级、DAILY_SUMMARY 日汇总',
    to_grain          VARCHAR(16) NOT NULL COMMENT '切换后的粒度：LINE 行级、DAILY_SUMMARY 日汇总',
    effective_date    DATE        NOT NULL COMMENT '生效业务日期：从这一天的业务日期起用切换后的粒度',
    status            VARCHAR(16) NOT NULL COMMENT '状态（SM-10）：PENDING 待生效、ACTIVE 已生效、CANCELLED 已取消',
    pending_marker    TINYINT     NULL COMMENT '待生效时是 1，别的状态是空；和企业、环境、来源系统一起唯一，保证一个来源系统同时只有一条待生效',
    submitted_by      BIGINT      NOT NULL COMMENT '提交人',
    submitted_by_name VARCHAR(64) NULL COMMENT '提交人当时的姓名；账号上没有登记姓名时为空',
    submitted_at      DATETIME(3) NOT NULL COMMENT '提交时间；每月次数按它所在的自然月算',
    cancelled_by      BIGINT      NULL COMMENT '撤销人；只有已取消有',
    cancelled_by_name VARCHAR(64) NULL COMMENT '撤销人当时的姓名',
    cancelled_at      DATETIME(3) NULL COMMENT '撤销时间；只有已取消有',
    activated_at      DATETIME(3) NULL COMMENT '系统把它标成已生效的时间；只有已生效有。粒度从哪天起用看 effective_date，不看这一列',
    updated_at        DATETIME(3) NOT NULL COMMENT '最近一次改动的时间',
    PRIMARY KEY (switch_id),
    UNIQUE KEY uk_upload_grain_switch_pending (enterprise_id, env, source_system, pending_marker),
    KEY idx_upload_grain_switch_list (enterprise_id, env, switch_id),
    KEY idx_upload_grain_switch_due (status, effective_date)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '上传粒度切换';
