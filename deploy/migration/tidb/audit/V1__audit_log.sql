-- 操作审计（T-M0-10；SEC-04、US-S13；PRD 05 第 7 节的 AUDIT_LOG）。
-- 登录、权限变更、规则变更、密钥操作、查询、导出、数据池变更、后台参数变更、带动关系的建立与解除、
-- 协议户名单的导入与导出、可见范围变更等关键操作各记一行或两行，由 backend/sdp-audit 写入。
-- 只追加：应用账号对审计库只有 INSERT（sdp_biz 另有 SELECT），没有 UPDATE、DELETE。
-- 一次有副作用的操作记两行：做之前记“开始”（outcome = STARTED），做完按真实结果再记一行，两行的 op_id 相同。
-- enterprise_id 是操作主体所属的企业；平台人员和平台级系统任务没有所属企业，记 0。被操作的数据属于谁，看 target_enterprise_id。
-- 不存密钥、口令，不存价格、金额、单家企业的数量、客户名称：写入组件在落库前已经把这些值换成“[已屏蔽]”。
-- 每行带摘要并和同一条链的上一行相连（chain_id、chain_seq、prev_digest、row_digest），用来发现事后的改动和中间缺行。
-- 保留 36 个月，过期的月分区归档后删除（partitions.conf）。
CREATE TABLE audit_log (
    enterprise_id        BIGINT       NOT NULL COMMENT '操作主体所属的企业；平台人员、平台级系统任务、没有登录的记 0',
    audit_date           DATE         NOT NULL COMMENT '发生日期（东八区），分区列',
    audit_id             BIGINT       NOT NULL COMMENT '行标识，雪花标识',
    op_id                BIGINT       NOT NULL COMMENT '同一次操作的各行共用，等于“开始”那一行的 audit_id；一次记完的等于自己的 audit_id',
    occurred_at          DATETIME(3)  NOT NULL COMMENT '这一行记下的时刻（东八区）',
    outcome              VARCHAR(16)  NOT NULL COMMENT 'STARTED 已开始，结果看同一 op_id 的后一行；SUCCESS 成功；FAILURE 失败；UNKNOWN 结果不确定',
    category             VARCHAR(32)  NOT NULL COMMENT '操作类型（SEC-04 的分类），取值见 AuditCategory',
    action               VARCHAR(48)  NOT NULL COMMENT '具体动作，取值见 AuditAction',
    actor_type           VARCHAR(16)  NOT NULL COMMENT 'USER 登录的人；SYSTEM 系统任务；ANONYMOUS 没有登录',
    actor_side           VARCHAR(16)  NOT NULL COMMENT 'UPSTREAM 上游厂家端；DOWNSTREAM 下游钢贸端；PLATFORM 平台运营后台；SYSTEM 系统',
    actor_user_id        BIGINT       NOT NULL COMMENT '用户标识；系统任务、没有登录的记 0',
    actor_name           VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '账号名；系统任务是任务名',
    actor_roles          VARCHAR(255) NOT NULL DEFAULT '' COMMENT '当时的角色编码，逗号分隔',
    target_enterprise_id BIGINT       NOT NULL COMMENT '被操作的数据属于哪家企业；操作自己企业的数据时等于 enterprise_id；不针对某一家企业的记 0',
    object_type          VARCHAR(48)  NOT NULL DEFAULT '' COMMENT '对象类型',
    object_id            VARCHAR(128) NOT NULL DEFAULT '' COMMENT '对象标识。密钥操作只记密钥的编号',
    summary              VARCHAR(512) NOT NULL DEFAULT '' COMMENT '操作内容',
    reason               VARCHAR(512) NOT NULL DEFAULT '' COMMENT '依据或事由',
    ref_no               VARCHAR(128) NOT NULL DEFAULT '' COMMENT '关联单号',
    before_value         TEXT         NULL COMMENT '变更前，JSON；敏感值已屏蔽',
    after_value          TEXT         NULL COMMENT '变更后，JSON；敏感值已屏蔽',
    error_code           INT          NULL COMMENT '失败时的错误码',
    failure_reason       VARCHAR(255) NULL COMMENT '失败原因：错误码的固定提示，或者异常的类名；不放异常的详细信息',
    request_id           VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '请求追踪号',
    client_ip            VARCHAR(45)  NOT NULL DEFAULT '' COMMENT '来源地址',
    app_name             VARCHAR(32)  NOT NULL COMMENT '由哪个应用写入',
    chain_id             BIGINT       NOT NULL COMMENT '摘要链的标识：一个应用实例一条链，写失败后另起一条',
    chain_seq            BIGINT       NOT NULL COMMENT '在链里的序号，从 1 开始，连续',
    prev_digest          CHAR(64)     NOT NULL COMMENT '链里上一行的摘要；链的第一行是 64 个 0',
    row_digest           CHAR(64)     NOT NULL COMMENT '本行内容加上一行摘要的 SHA-256',
    digest_version       TINYINT      NOT NULL COMMENT '摘要算法的版本',
    PRIMARY KEY (enterprise_id, audit_date, audit_id) CLUSTERED,
    -- 三个索引都以 audit_id 结尾：按“日期、行标识”倒序取一页时可以顺着索引读，只读一页，不用把这段时间的行全取出来再排序。
    KEY idx_actor (enterprise_id, actor_user_id, audit_date, audit_id),
    KEY idx_category (enterprise_id, category, audit_date, audit_id),
    KEY idx_target (enterprise_id, target_enterprise_id, audit_date, audit_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '操作审计，只追加'
PARTITION BY RANGE COLUMNS (audit_date) (
    PARTITION p202611 VALUES LESS THAN ('2026-12-01')
);
