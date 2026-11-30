-- 厂家资格（T-M1-08，PRD 04 的 SM-01，PRD 05 的 MILL_QUALIFICATION）：一家生产厂家以上游身份取得的资格，一家企业一份。
-- “未申请”没有行；第一次提交申请时建这一行，以后驳回后重新申请、到期复核、暂停、恢复、撤销改的都是这一行。
-- 状态只通过带条件的更新改变（WHERE status = 原状态 AND status_version = 原版本号），并发时只有一个成功。
-- 企业名称是提交时从货袋子企业认证带入的快照：资格通过之前企业在本板块还没有上游档案。
-- 撤销要两个人：一人提出（记在 revoke_ 开头的五列里，状态不变），另一人确认以后才改成已撤销；状态一变这五列清空。
-- 资格大类另存在 qualification_category 里；可见范围不存，由有效的资格大类现算。
-- 不是大表：最多和申请过资格的厂家一样多。按主键、按企业（唯一键）点查；
-- 运营按状态看列表走 idx_mq_status_id，不分状态走主键；看快到期的、到期任务按（状态，有效期至）取，走 idx_mq_status_valid。
CREATE TABLE mill_qualification (
    qualification_id       BIGINT        NOT NULL COMMENT '资格标识，雪花',
    enterprise_id          BIGINT        NOT NULL COMMENT '厂家的企业标识。一家企业一份资格',
    enterprise_name        VARCHAR(200)  NOT NULL COMMENT '最近一次提交时企业在货袋子认证的名称',
    status                 VARCHAR(16)   NOT NULL COMMENT '状态：PENDING_FIRST 待初审，SUPPLEMENT 待补充，PENDING_SECOND 待复核，REJECTED 已驳回，APPROVED 已通过，SUSPENDED 已暂停，EXPIRED 已到期，REVOKED 已撤销',
    status_version         BIGINT        NOT NULL COMMENT '状态版本号，从 1 起，这一行每被业务操作改一次加 1（延续有效期、换成新的申请也加）',
    has_steel              TINYINT       NOT NULL COMMENT '登记的资格大类里有没有钢材：1 有，0 没有。还没有通过过的是 0',
    has_non_steel          TINYINT       NOT NULL COMMENT '登记的资格大类里有没有非钢材：1 有，0 没有。还没有通过过的是 0',
    valid_from             DATE          NULL     COMMENT '资格有效期起。还没有通过过的为空',
    valid_to               DATE          NULL     COMMENT '资格有效期至（含当天）。还没有通过过的为空',
    reason_code            VARCHAR(32)   NULL     COMMENT '最近一次暂停、撤销的原因：MATERIAL_EXPIRED 材料过期，PRODUCTION_STOPPED 已停产，FALSE_DECLARATION 申报不实，SCOPE_CHANGED 经营范围变更不再生产，OTHER 其他',
    status_note            VARCHAR(500)  NULL     COMMENT '最近一次驳回的理由，暂停、恢复、撤销的依据',
    affiliates             VARCHAR(2000) NULL     COMMENT '通过时登记的集团关联企业名称，换行分开。只是标注，归并另走集团归并的登记和复核',
    current_application_id BIGINT        NOT NULL COMMENT '最近一份申请的标识',
    reminded_days          INT           NULL     COMMENT '这一个有效期里已经发过“即将到期”提醒的最小一档天数；有效期变了清空',
    revoke_proposed_by     BIGINT        NULL     COMMENT '提出撤销、还在等另一人确认的人的用户标识；没有待确认的撤销为空',
    revoke_proposed_name   VARCHAR(64)   NULL     COMMENT '提出撤销的人的姓名',
    revoke_proposed_at     DATETIME(3)   NULL     COMMENT '提出撤销的时间',
    revoke_reason_code     VARCHAR(32)   NULL     COMMENT '提出撤销时选的原因，取值同 reason_code',
    revoke_basis           VARCHAR(500)  NULL     COMMENT '提出撤销时写的依据',
    status_changed_at      DATETIME(3)   NOT NULL COMMENT '最近一次状态变更的时间',
    created_at             DATETIME(3)   NOT NULL COMMENT '建立时间',
    updated_at             DATETIME(3)   NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (qualification_id) CLUSTERED,
    UNIQUE KEY uk_mq_enterprise (enterprise_id),
    KEY idx_mq_status_valid (status, valid_to, qualification_id),
    KEY idx_mq_status_id (status, qualification_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '厂家资格';
