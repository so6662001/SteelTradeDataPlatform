-- 统计维度、分段与取值表的变更日志（T-M1-02）。只记已经生效的变更，和变更在同一个事务里写；留痕以审计库为准。
-- 规格归一规则的每次变更（待归一写法的处理、标准规格清单新增规格、公称口径与外径对照表新增写法、合并组和容差的调整）
-- 都在这里有一行，记着变更类型、复核时间和去向的规格（V0.13，PV-134、MD-42）。
-- 归一回补批次（T-M1-05、T-M4-10）用 log_id 引用一次变更：待回补项就是 history_handling 是 BACKFILL 的行。
-- history_handling 记这次变更对已经入库的历史数据怎么办（PRD 08 第 1.7 节）：
--   BACKFILL 在回补的适用范围内，等回补生效日按批处理；RECALC 不在回补范围内，可以另行申请重算；
--   KEEP 容差调小，已经入库的数据不移出；NONE 不涉及历史数据。
-- 查法：页面按 log_id 从新到旧翻页走主键；回补批次按 history_handling 取某个 log_id 之后的行走 idx_md_dim_change_log_history。
CREATE TABLE md_dim_change_log (
    log_id           BIGINT       NOT NULL COMMENT '雪花标识，按它倒序就是按时间倒序；归一回补批次用它引用这次变更',
    change_type      VARCHAR(24)  NOT NULL COMMENT 'SPEC_ADD 标准规格清单新增规格，VALUE_ADD 取值表新增取值（含候选入表），CANDIDATE_ADD 登记候选取值，CANDIDATE_DROP 忽略候选取值，VALUE_ENABLE 启用，VALUE_DISABLE 停用，ALIAS_ADD 登记别名或等价写法（含对到已有的标准规格、确认按公称口径还是外径），ALIAS_REMOVE 去掉别名，DN_ENTRY_ADD 对照表新增公称口径或写法，DN_ENTRY_REMOVE 对照表去掉写法，MERGE_GROUP_SAVE 新建或调整合并组，MERGE_GROUP_DISSOLVE 解散合并组，TOLERANCE_ADJUST 调整外径匹配容差，BAND_PUBLISH 分段字典发布新版本，THEORY_WEIGHT_SAVE 保存理论重量',
    from_pending     TINYINT(1)   NOT NULL COMMENT '是不是对待归一队列里一种写法的处理：1 是，0 不是',
    object_type      VARCHAR(16)  NOT NULL COMMENT 'STD_VALUE 标准规格或取值，ALIAS 别名，DN_MAP 对照表，MERGE_GROUP 合并组，TOLERANCE 容差，BAND_SCHEME 分段字典，THEORY_WEIGHT 理论重量',
    object_id        VARCHAR(32)  NOT NULL COMMENT '对象标识',
    object_name      VARCHAR(64)  NOT NULL COMMENT '对象名称',
    product_id       BIGINT       NOT NULL COMMENT '涉及的品名；不针对一个品名的为 0',
    dim_id           BIGINT       NOT NULL COMMENT '涉及的维度；不针对一个维度的为 0',
    enterprise_id    BIGINT       NOT NULL COMMENT '只对哪家企业起作用；0 是全部企业',
    raw_text         VARCHAR(64)  NULL COMMENT '涉及的规格写法（待归一的写法、新增的写法、新增的规格）；没有时为空',
    target_code      VARCHAR(64)  NULL COMMENT '去向的规格：这种写法生效以后归到哪个标准规格或取值；没有时为空',
    history_handling VARCHAR(16)  NOT NULL COMMENT 'BACKFILL 等回补批次，RECALC 可另行申请重算，KEEP 已入库的不移出，NONE 不涉及历史数据',
    content          VARCHAR(500) NOT NULL COMMENT '变更内容，给人看的一句话',
    impact           VARCHAR(200) NULL COMMENT '影响评估，给人看的一句话；没有时为空',
    change_ref       VARCHAR(64)  NULL COMMENT '变更单号；没有时为空',
    operator_id      BIGINT       NOT NULL COMMENT '提交这次变更的人的用户标识',
    operator_name    VARCHAR(64)  NOT NULL COMMENT '提交这次变更的人的姓名',
    reviewed_at      DATETIME(3)  NULL COMMENT '复核通过的时间，由主数据变更流程带进来；没有时为空',
    occurred_at      DATETIME(3)  NOT NULL COMMENT '生效时间，按数据库的时钟',
    PRIMARY KEY (log_id) CLUSTERED,
    KEY idx_md_dim_change_log_history (history_handling, log_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '统计维度、分段与取值表的变更日志';
