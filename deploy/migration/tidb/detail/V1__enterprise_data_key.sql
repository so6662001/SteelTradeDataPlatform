-- 企业数据密钥（T-M0-04，architecture.md 第 3.5 节）。
-- 明细库的价格、金额列用按企业生成的数据密钥加密；数据密钥本身由主密钥加密以后存在这里，库里没有明文密钥。
-- 只追加：轮换时新增一个版本，旧版本留着解旧数据。生效的是版本号最大的那一个。
-- 放在明细库：只有能访问明细库的应用（数据处理、聚合、下游自查）拿得到，上游查询和业务服务的账号读不到。
CREATE TABLE enterprise_data_key (
    enterprise_id BIGINT         NOT NULL COMMENT '企业标识',
    key_version   INT            NOT NULL COMMENT '数据密钥的版本，从 1 开始',
    master_key_id VARCHAR(64)    NOT NULL COMMENT '加密这个数据密钥用的主密钥的标识',
    wrapped_key   VARBINARY(512) NOT NULL COMMENT '主密钥加密后的数据密钥',
    created_at    DATETIME(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (enterprise_id, key_version) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '企业数据密钥（密文）';
