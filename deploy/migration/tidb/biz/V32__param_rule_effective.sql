-- 整份规则型的变更（带动奖励规则、商品价格、规模档这类）此刻生效的内容（T-M0-12 参数中心与双人复核）。一个对象一行。
-- 和 param_effective 分开放，是因为规则的内容可能比参数敏感（例如合同价），不能跟着参数一起授权给面向外部的应用。
-- 只有业务后台读写（sdp_biz 的库级权限），不授权给别的应用账号；哪一类规则以后确实要给别的应用读，由那个任务单独提出。
-- 小表，不分区。
CREATE TABLE param_rule_effective (
    param_type      VARCHAR(32)   NOT NULL COMMENT '变更类型编码',
    object_key      VARCHAR(64)   NOT NULL COMMENT '对象键',
    version_no      INT           NOT NULL COMMENT '此刻生效的版本号，从 1 起',
    param_value     TEXT          NOT NULL COMMENT '此刻生效的内容',
    effective_from  DATETIME(3)   NOT NULL COMMENT '从什么时候起生效',
    change_id       BIGINT        NOT NULL COMMENT '对应的变更标识',
    updated_at      DATETIME(3)   NOT NULL COMMENT '这一行最后一次更新的时间',
    PRIMARY KEY (param_type, object_key) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '规则型变更此刻生效的内容';
