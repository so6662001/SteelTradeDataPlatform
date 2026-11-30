-- 待回补项（T-M1-05，V0.13，MD-42、PV-134）。规格归一类变更（标准规格清单新增规格、给标准规格登记别名或等价写法、
-- 公称口径与外径对照表新增公称口径或写法）复核通过后一个操作生成一行，挂到一个回补批次上；不在回补范围内的变更不生成。
-- dim_log_id 在变更生效时补上（md_dim_change_log 的标识）；为空表示这项变更还没有生效，批次执行时要跳过。
-- enterprise_count、row_count、done_note、miss_note 由批次的执行（T-M4-10）写；涉及的企业数只给平台内部排查，
-- 不对厂家和下游显示。没有手工提前回补、单项强制回补的入口（MD-42）。
-- 小表：一年几千行，不分区。只有业务后台读写。
CREATE TABLE norm_backfill_item (
    item_id             BIGINT        NOT NULL COMMENT '待回补项标识（雪花）',
    batch_id            BIGINT        NOT NULL COMMENT '挂在哪个回补批次上',
    change_id           BIGINT        NOT NULL COMMENT '来自哪张主数据变更单',
    change_no           VARCHAR(32)   NOT NULL COMMENT '变更单号',
    op_index            INT           NOT NULL COMMENT '变更单里的第几个操作，从 0 起',
    change_type         VARCHAR(32)   NOT NULL COMMENT '变更种类，同 md_dim_change_log.change_type：SPEC_ADD、ALIAS_ADD、DN_ENTRY_ADD',
    product_id          BIGINT        NOT NULL COMMENT '品名标识；对照表这类不属于一个品名的为 0',
    product_name        VARCHAR(64)   NOT NULL COMMENT '品名，给人看的；不属于一个品名的写适用范围',
    change_text         VARCHAR(256)  NOT NULL COMMENT '规格写法或清单变更',
    target_spec         VARCHAR(64)       NULL COMMENT '去向的规格',
    handler_id          BIGINT        NOT NULL COMMENT '处理人（变更单的提交人）的用户标识',
    handler_name        VARCHAR(64)   NOT NULL COMMENT '处理人的姓名',
    reviewer_id         BIGINT        NOT NULL COMMENT '复核人的用户标识',
    reviewer_name       VARCHAR(64)   NOT NULL COMMENT '复核人的姓名',
    reviewed_at         DATETIME(3)   NOT NULL COMMENT '复核通过的时间',
    change_effective_date DATE        NOT NULL COMMENT '这项变更的生效日期',
    dim_log_id          BIGINT            NULL COMMENT '变更生效后在 md_dim_change_log 里的标识；还没生效的为空',
    carried_from_batch_id BIGINT          NULL COMMENT '上一批没有达到条件、留到这一批的：原来的批次标识',
    enterprise_count    INT               NULL COMMENT '涉及的企业数，执行时统计；只给平台内部排查',
    row_count           BIGINT            NULL COMMENT '涉及的行数，执行时统计',
    done_note           VARCHAR(512)      NULL COMMENT '回补了哪些周期和地区',
    miss_note           VARCHAR(512)      NULL COMMENT '哪些没有达到条件',
    created_at          DATETIME(3)   NOT NULL COMMENT '这一行的写入时间',
    updated_at          DATETIME(3)   NOT NULL COMMENT '这一行最后一次更新的时间',
    PRIMARY KEY (item_id) CLUSTERED,
    UNIQUE KEY uk_norm_backfill_item_op (change_id, op_index, batch_id),
    KEY idx_norm_backfill_item_batch (batch_id, item_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '归一回补批次的待回补项';
