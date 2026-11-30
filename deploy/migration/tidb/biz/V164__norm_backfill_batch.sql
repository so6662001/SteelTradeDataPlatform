-- 归一回补批次（T-M1-05，V0.13，MD-42、PV-134）。一个回补生效日一行；规格归一类变更复核通过后生成的待回补项挂在它下面。
-- 状态照 PRD 05：PENDING 待执行，RUNNING 执行中，PUBLISHED 已发布，CHECK_FAILED 检查未通过（整批不发布）。
-- 这里只建批次、挂待回补项、给页面查；批次的执行（逐个历史格子判定、发布前检查）在 T-M4-10，执行时间和说明由它写。
-- 小表：一年十几行，不分区。只有业务后台读写。
CREATE TABLE norm_backfill_batch (
    batch_id            BIGINT        NOT NULL COMMENT '批次标识（雪花）',
    effective_date      DATE          NOT NULL COMMENT '回补生效日：整周期的首日',
    status              VARCHAR(16)   NOT NULL COMMENT '状态，见表头',
    started_at          DATETIME(3)       NULL COMMENT '开始执行的时间',
    finished_at         DATETIME(3)       NULL COMMENT '执行结束的时间',
    note                VARCHAR(512)      NULL COMMENT '执行结果的说明',
    created_at          DATETIME(3)   NOT NULL COMMENT '这一行的写入时间',
    updated_at          DATETIME(3)   NOT NULL COMMENT '这一行最后一次更新的时间',
    PRIMARY KEY (batch_id) CLUSTERED,
    UNIQUE KEY uk_norm_backfill_batch_date (effective_date)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '归一回补批次';
