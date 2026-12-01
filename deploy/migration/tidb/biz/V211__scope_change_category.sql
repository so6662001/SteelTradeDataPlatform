-- 可见范围变更单涉及的资格大类（T-M1-09）：一张变更单一个大类一行。
-- 增加的：提交时写申报的自产品名，资格审核通过时改成核实的；减少的：写发起时登记着的品名和受影响内容的四个数（UP-117、OP-26）。
-- open_enterprise_id 在变更单没有办完（待资格审核、待复核、待生效）时等于企业标识，办完（已执行、已驳回、已撤回）置空；
-- 它和大类编码一起唯一，由库保证同一家企业的同一个大类同时只有一张没有办完的变更单，两个人同时发起时后到的插不进去。
-- 不是大表。按 (change_id) 走主键前缀；查一家企业哪些大类有没办完的变更单走 uk_scc_open。
CREATE TABLE scope_change_category (
    change_id          BIGINT        NOT NULL COMMENT '变更单标识',
    category_code      VARCHAR(32)   NOT NULL COMMENT '资格大类的编码',
    enterprise_id      BIGINT        NOT NULL COMMENT '资格登记在哪家企业名下',
    steel              TINYINT       NOT NULL COMMENT '发起时这个大类是不是钢材：1 是，0 不是',
    product_ids        VARCHAR(1000) NOT NULL COMMENT '自产品名，品名标识用逗号分开。增加：先是申报的，资格审核通过后是核实的；减少：发起时登记着的',
    pool_enterprises   INT           NULL     COMMENT '减少：只因这个大类进入数据池的企业数；没有来源、增加的为空',
    export_files       INT           NULL     COMMENT '减少：内容含这个大类的导出文件数；没有来源、增加的为空',
    scheduled_tasks    INT           NULL     COMMENT '减少：含这个大类的定时发送和拉取任务数；没有来源、增加的为空',
    query_plans        INT           NULL     COMMENT '减少：涉及这个大类的查询方案数；没有来源、增加的为空',
    open_enterprise_id BIGINT        NULL     COMMENT '变更单没有办完时等于 enterprise_id，办完置空',
    created_at         DATETIME(3)   NOT NULL COMMENT '建立时间',
    updated_at         DATETIME(3)   NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (change_id, category_code) CLUSTERED,
    UNIQUE KEY uk_scc_open (open_enterprise_id, category_code)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '可见范围变更单涉及的资格大类';
