-- 清除已上传价格的请求（T-M2-05；US-D15 第 2 条，DN-74；docs/dev/architecture.md 第 3.2 节：下游业务服务不直接改明细）。
-- 企业提交“清除已上传数据中的价格与金额字段”时登记一行，随后发消息给数据处理服务去清；这张表记请求和它走到了哪一步。
-- 清除只清价格和金额及其口径，销量保留；已披露的历史价格聚合不回溯（PV-58）。执行在数据处理服务那一头（T-M2-06、T-M2-11）。
-- 状态只往前走：REQUESTED 已登记 → DISPATCHED 消息已交出去 → COMPLETED 已清除完。只插入和更新状态，不删。
-- 页面按企业列请求、按标识倒着翻页：走 idx_price_purge_request_ent。
-- 把停在已登记的请求补发出去（先提交的先发）：走 idx_price_purge_request_status。
CREATE TABLE price_purge_request (
    request_id        BIGINT      NOT NULL COMMENT '请求的内部标识（雪花）',
    enterprise_id     BIGINT      NOT NULL COMMENT '所属企业',
    range_type        VARCHAR(16) NOT NULL COMMENT '清除范围：ALL 全部已上传的、BEFORE_DATE 指定业务日期之前的',
    before_date       DATE        NULL COMMENT '范围是 BEFORE_DATE 时：清业务日期早于这一天的；ALL 时为空',
    status            VARCHAR(16) NOT NULL COMMENT '状态：REQUESTED 已登记、DISPATCHED 已交给数据处理服务、COMPLETED 已清除完',
    requested_by      BIGINT      NOT NULL COMMENT '提交的人',
    requested_by_name VARCHAR(64) NULL COMMENT '提交的人当时的姓名；账号上没有登记姓名时为空',
    requested_at      DATETIME(3) NOT NULL COMMENT '提交时间（东八区）；清的是平台在这之前收到的数据',
    dispatched_at     DATETIME(3) NULL COMMENT '消息交出去的时间',
    completed_at      DATETIME(3) NULL COMMENT '清除完成的时间',
    PRIMARY KEY (request_id),
    KEY idx_price_purge_request_ent (enterprise_id, request_id),
    KEY idx_price_purge_request_status (status, request_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '清除已上传价格的请求';
