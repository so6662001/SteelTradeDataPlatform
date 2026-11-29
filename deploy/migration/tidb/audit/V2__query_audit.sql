-- 查询审计（T-M0-10；PV-40、SEC-04、SEC-11；PRD 05 第 4 节的 QUERY_AUDIT）。
-- 每一次经过聚合引擎的查询、导出、定时发送、接口取数记一行，由 backend/sdp-audit 写入。
-- 只记查询条件和单元格计数，不记返回的数值：这张表没有任何存放结果的列。
-- 含价格的查询和导出用 includes_price 单独标出来（SEC-11）。
-- 只追加：应用账号对审计库只有 INSERT（sdp_biz 另有 SELECT），没有 UPDATE、DELETE。
-- enterprise_id 是查询方所属的企业（上游厂家端的查询就是上游企业）；平台人员记 0。
-- 摘要链的含义同 audit_log。保留 36 个月，过期的月分区归档后删除（partitions.conf）。
CREATE TABLE query_audit (
    enterprise_id    BIGINT        NOT NULL COMMENT '查询方所属的企业；平台人员、平台级系统任务记 0',
    audit_date       DATE          NOT NULL COMMENT '发生日期（东八区），分区列',
    audit_id         BIGINT        NOT NULL COMMENT '行标识，雪花标识',
    occurred_at      DATETIME(3)   NOT NULL COMMENT '查询的时刻（东八区）',
    outcome          VARCHAR(16)   NOT NULL COMMENT 'SUCCESS 已返回结果；FAILURE 被拒绝或出错',
    channel          VARCHAR(24)   NOT NULL COMMENT '出口类型，取值见 QueryChannel：看板、多维查询、导出、定时发送、接口',
    includes_price   TINYINT       NOT NULL COMMENT '查询的内容是否含价格、金额：1 是，0 否（SEC-11 要求单独留痕）',
    actor_type       VARCHAR(16)   NOT NULL COMMENT 'USER 登录的人；SYSTEM 系统任务（定时发送）',
    actor_side       VARCHAR(16)   NOT NULL COMMENT 'UPSTREAM、DOWNSTREAM、PLATFORM、SYSTEM',
    actor_user_id    BIGINT        NOT NULL COMMENT '用户标识；系统任务记 0',
    actor_name       VARCHAR(64)   NOT NULL DEFAULT '' COMMENT '账号名；系统任务是任务名',
    actor_roles      VARCHAR(255)  NOT NULL DEFAULT '' COMMENT '当时的角色编码，逗号分隔',
    buyer_id         BIGINT        NOT NULL COMMENT '购买主体；没有的记 0',
    member_version   VARCHAR(64)   NOT NULL DEFAULT '' COMMENT '查询用的数据池成员版本',
    param_version    INT           NULL COMMENT '判定用的披露参数版本',
    view_code        VARCHAR(64)   NOT NULL DEFAULT '' COMMENT '查的是哪个视图或看板组件',
    conditions       TEXT          NOT NULL COMMENT '查询条件，JSON：指标、维度、粒度、日期范围、筛选项的编码。不含任何结果',
    hit_cells        INT           NOT NULL COMMENT '命中的单元格数',
    masked_cells     INT           NOT NULL COMMENT '其中被屏蔽的单元格数',
    masked_breakdown VARCHAR(1024) NOT NULL DEFAULT '' COMMENT '按屏蔽原因分的单元格数，JSON',
    export_rows      INT           NULL COMMENT '导出的行数；不是导出时为空',
    export_no        VARCHAR(64)   NOT NULL DEFAULT '' COMMENT '导出编号；不是导出时为空串',
    error_code       INT           NULL COMMENT '被拒绝或出错时的错误码',
    request_id       VARCHAR(64)   NOT NULL DEFAULT '' COMMENT '请求追踪号',
    client_ip        VARCHAR(45)   NOT NULL DEFAULT '' COMMENT '来源地址',
    app_name         VARCHAR(32)   NOT NULL COMMENT '由哪个应用写入',
    chain_id         BIGINT        NOT NULL COMMENT '摘要链的标识',
    chain_seq        BIGINT        NOT NULL COMMENT '在链里的序号，从 1 开始，连续',
    prev_digest      CHAR(64)      NOT NULL COMMENT '链里上一行的摘要；链的第一行是 64 个 0',
    row_digest       CHAR(64)      NOT NULL COMMENT '本行内容加上一行摘要的 SHA-256',
    digest_version   TINYINT       NOT NULL COMMENT '摘要算法的版本',
    PRIMARY KEY (enterprise_id, audit_date, audit_id) CLUSTERED,
    -- 以 audit_id 结尾：按“日期、行标识”倒序取一页时可以顺着索引读，只读一页。
    KEY idx_actor (enterprise_id, actor_user_id, audit_date, audit_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '查询审计，只追加，不记返回的数值'
PARTITION BY RANGE COLUMNS (audit_date) (
    PARTITION p202611 VALUES LESS THAN ('2026-12-01')
);
