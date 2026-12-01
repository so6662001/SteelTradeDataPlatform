-- 对范围外品类的请求，按天合计（T-M1-09，OP-26、US-O06 的范围异常监控）：厂家账号请求了资格大类之外的品类，请求被拒绝以后记到这里。
-- 一天、一家企业、一个账号、一个大类、一个入口一行，同一天再来就把次数加上去（INSERT … ON DUPLICATE KEY UPDATE），不存每一次请求。
-- 监控页看近 7 日，按 (stat_date) 走主键前缀的范围。
-- 不是大表：只有被拒绝的越界请求才记，行数的上限是 天数 × 账号数 × 大类数 × 入口数。主键以日期开头是为了按天取，
-- 写入量小（只在越界时写），不构成写入热点。旧行的清理这一批没有做。
CREATE TABLE scope_out_request_daily (
    stat_date       DATE         NOT NULL COMMENT '哪一天（东八区）',
    enterprise_id   BIGINT       NOT NULL COMMENT '发起请求的厂家的企业标识',
    account_key     VARCHAR(64)  NOT NULL COMMENT '账号：人是 U: 加用户标识，接口应用是 A: 加应用标识',
    category_code   VARCHAR(32)  NOT NULL COMMENT '请求的、不在可见范围里的大类的编码',
    entry           VARCHAR(24)  NOT NULL COMMENT '入口：PAGE 页面，QUERY_PLAN 保存的查询方案，EXPORT 导出，PULL_API 数据拉取接口，SCHEDULED_TASK 定时任务，OTHER 其他',
    enterprise_name VARCHAR(200) NOT NULL COMMENT '当时这家企业的名称',
    account_label   VARCHAR(100) NOT NULL COMMENT '给运营看的账号：人是姓名，接口应用是“接口应用”加应用标识',
    request_count   BIGINT       NOT NULL COMMENT '这一天的请求次数',
    last_at         DATETIME(3)  NOT NULL COMMENT '这一天最近一次请求的时间',
    created_at      DATETIME(3)  NOT NULL COMMENT '这一天第一次请求的时间',
    updated_at      DATETIME(3)  NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (stat_date, enterprise_id, account_key, category_code, entry) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '对范围外品类的请求（按天合计）';
