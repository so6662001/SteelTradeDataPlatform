-- 协议签署记录（T-M1-10，PRD 05 的 AGREEMENT_SIGNING，DN-01）：哪家企业、由谁、在什么时候确认了哪种协议的哪个版本。
-- 一期用“在线勾选确认”代替电子签约（PRD 09 第 3 节的兜底），所以这里只有在线确认的记录。
-- 一家企业对同一种协议的同一个版本只有一行：重复确认不产生新行。只插入，不修改不删除。
-- 确认人和确认时间由服务端按登录态和服务器时间记。
-- 不是大表。按企业读走主键（企业标识开头）；signing_id 只是给接口引用的标识。
CREATE TABLE agreement_signing (
    enterprise_id     BIGINT      NOT NULL COMMENT '企业标识',
    agreement_type    VARCHAR(32) NOT NULL COMMENT '协议的种类：DATA_AUTHORIZATION 数据授权协议',
    agreement_version VARCHAR(32) NOT NULL COMMENT '确认的是哪个版本',
    signing_id        BIGINT      NOT NULL COMMENT '签署记录的标识，雪花',
    signer_user_id    BIGINT      NOT NULL COMMENT '确认人的用户标识',
    signer_name       VARCHAR(64) NOT NULL COMMENT '确认人的姓名',
    sign_method       VARCHAR(16) NOT NULL COMMENT '签署方式：ONLINE_CONFIRM 在线勾选确认',
    signed_at         DATETIME(3) NOT NULL COMMENT '确认时间，服务器时间',
    PRIMARY KEY (enterprise_id, agreement_type, agreement_version) CLUSTERED,
    UNIQUE KEY uk_as_signing (signing_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '协议签署记录';
