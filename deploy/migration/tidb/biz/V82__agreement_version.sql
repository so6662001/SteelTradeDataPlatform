-- 协议的版本（T-M1-10）：每种协议发布过哪些版本、各从什么时候起生效。现行版本是已经生效的里面生效时间最晚的那一个。
-- 企业确认的是哪个版本记在 agreement_signing 里；协议更新以后企业有没有确认过现行版本，两张表一对就知道。
-- 协议正文不存在这里，只存放在哪里和正文的摘要（确认的是哪一份文本以摘要为准）。
-- 这张表只读不改：发布新版本就是插入一行。发布的后台功能这一批没有，测试环境的初始版本由种子脚本登记。
-- 不是大表（几行）。找现行版本走 (agreement_type, effective_at) 索引。
CREATE TABLE agreement_version (
    agreement_type VARCHAR(32)  NOT NULL COMMENT '协议的种类：DATA_AUTHORIZATION 数据授权协议',
    version        VARCHAR(32)  NOT NULL COMMENT '版本号，例如 V1.0',
    title          VARCHAR(100) NOT NULL COMMENT '协议的名称',
    content_url    VARCHAR(500) NULL     COMMENT '协议正文放在哪里',
    content_sha256 CHAR(64)     NULL     COMMENT '协议正文的 SHA-256 摘要，十六进制小写',
    effective_at   DATETIME(3)  NOT NULL COMMENT '从什么时候起生效',
    created_at     DATETIME(3)  NOT NULL COMMENT '登记时间',
    PRIMARY KEY (agreement_type, version) CLUSTERED,
    KEY idx_av_effective (agreement_type, effective_at)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '协议的版本';
