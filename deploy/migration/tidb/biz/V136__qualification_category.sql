-- 资格大类（T-M1-08，PRD 05 的 QUALIFICATION_CATEGORY，AUTH-13）：一家厂家现在登记的资格大类和核实的自产品名。
-- 资格生效（复核通过）时登记；到期复核通过时按复核的结论更新。企业不能写这张表。
-- 一个大类现在有效 = 所属资格是“已通过” + 这一行是 ACTIVE + 今天不晚于 valid_to。
-- 厂家的可见范围不存表：等于它所在购买主体各成员企业现在有效的资格大类的并集（PV-118），每次现算。
-- 不是大表。按 (qualification_id) 走主键前缀；按企业取走 idx_qc_enterprise。
CREATE TABLE qualification_category (
    qualification_id      BIGINT        NOT NULL COMMENT '所属的厂家资格',
    category_code         VARCHAR(32)   NOT NULL COMMENT '资格大类的编码',
    enterprise_id         BIGINT        NOT NULL COMMENT '厂家的企业标识',
    steel                 TINYINT       NOT NULL COMMENT '登记时这个大类是不是钢材：1 是，0 不是',
    product_ids           VARCHAR(1000) NOT NULL COMMENT '核实的自产品名，品名标识用逗号分开',
    status                VARCHAR(16)   NOT NULL COMMENT '状态：ACTIVE 有效，REMOVED 已移除（到期复核时不再登记）',
    valid_from            DATE          NOT NULL COMMENT '这个大类的有效期起',
    valid_to              DATE          NOT NULL COMMENT '这个大类的有效期至（含当天）',
    source_application_id BIGINT        NOT NULL COMMENT '最近一次登记或更新它的申请',
    created_at            DATETIME(3)   NOT NULL COMMENT '建立时间',
    updated_at            DATETIME(3)   NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (qualification_id, category_code) CLUSTERED,
    KEY idx_qc_enterprise (enterprise_id, category_code)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '厂家的资格大类';
