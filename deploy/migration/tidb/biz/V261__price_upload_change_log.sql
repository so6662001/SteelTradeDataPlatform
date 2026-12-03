-- 价格上传的变更记录（T-M2-05；US-D14 第 7 条，PG-D05 价格上传一块块底的“开关、范围、用途的变更记录”）。
-- 一次变更一行，只插入，不改、不删。类型：开关、范围、用途、口径默认值、清除。
-- 改范围、改口径默认值的在 detail 里记下改成了什么（JSON），页面的记录能看出改成了什么；别的类型为空。
-- 内容里没有任何价格数据，只有设置本身。
-- 页面按企业列变更记录、按标识倒着翻页：走 idx_price_upload_change_log_ent。
CREATE TABLE price_upload_change_log (
    change_id       BIGINT       NOT NULL COMMENT '这次变更的内部标识（雪花）',
    enterprise_id   BIGINT       NOT NULL COMMENT '所属企业',
    change_type     VARCHAR(16)  NOT NULL COMMENT '类型：SWITCH 开关、SCOPE 范围、USAGE 用途、DEFAULTS 口径默认值、PURGE 清除',
    summary         VARCHAR(255) NOT NULL COMMENT '变更内容的一句话说明',
    detail          TEXT         NULL COMMENT '改范围是四个维度的清单，改口径是三个默认值（JSON）；别的类型为空',
    changed_by      BIGINT       NOT NULL COMMENT '操作人',
    changed_by_name VARCHAR(64)  NULL COMMENT '操作人当时的姓名；账号上没有登记姓名时为空',
    created_at      DATETIME(3)  NOT NULL COMMENT '变更时间（东八区）',
    PRIMARY KEY (change_id),
    KEY idx_price_upload_change_log_ent (enterprise_id, change_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '价格上传的变更记录';
