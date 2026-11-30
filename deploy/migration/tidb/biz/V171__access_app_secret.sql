-- 接入应用的密钥（T-M2-01；US-D05，SEC-01）。一个应用每生成一把密钥一行：创建时一把，每轮换一次多一把。
-- 小表。库里没有密钥的明文：secret_cipher 是主密钥加密后的密文（验签是 HMAC，只存摘要验不了），
-- 密钥失效以后密文清空，只留编号、末四位和时间。
-- 页面按企业和环境找现行的密钥（idx_access_secret_enterprise）；网关按应用找还能用的密钥（唯一索引的第一列）。
CREATE TABLE access_app_secret (
    secret_id     BIGINT         NOT NULL COMMENT '密钥编号（雪花）；审计里只记它',
    app_id        BIGINT         NOT NULL COMMENT '属于哪个应用',
    enterprise_id BIGINT         NOT NULL COMMENT '所属企业',
    env           VARCHAR(16)    NOT NULL COMMENT '环境：PROD、SANDBOX，和应用的一样',
    secret_seq    INT            NOT NULL COMMENT '这个应用的第几把密钥，从 1 起',
    status        VARCHAR(16)    NOT NULL COMMENT '状态：ACTIVE 现行、RETIRING 并行期里的旧密钥、RETIRED 已失效',
    secret_cipher VARBINARY(512) NULL COMMENT '主密钥加密后的密文；失效以后清空',
    master_key_id VARCHAR(64)    NULL COMMENT '是哪个主密钥加密的；失效以后清空',
    secret_tail   VARCHAR(8)     NOT NULL COMMENT '明文的末四位，页面上用来认是哪一把',
    expires_at    DATETIME(3)    NOT NULL COMMENT '有效期到什么时候（不含这一刻）',
    retire_at     DATETIME(3)    NULL COMMENT '并行期里的旧密钥什么时候失效（不含这一刻）',
    retired_at    DATETIME(3)    NULL COMMENT '实际标成失效的时间',
    created_by    BIGINT         NOT NULL COMMENT '生成这把密钥的人',
    created_at    DATETIME(3)    NOT NULL COMMENT '生成时间',
    updated_at    DATETIME(3)    NOT NULL COMMENT '最近一次改动的时间',
    PRIMARY KEY (secret_id),
    UNIQUE KEY uk_access_secret_seq (app_id, secret_seq),
    KEY idx_access_secret_enterprise (enterprise_id, env, status)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '接入应用的密钥';
