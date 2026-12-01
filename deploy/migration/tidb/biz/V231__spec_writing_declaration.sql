-- 规格写法声明（T-M2-03 第二步；需求 DN-131、PV-131；PRD V1.3 的 US-D36、PG-D05，05 的 SPEC_WRITING_DECLARATION）。
-- 企业声明本企业焊管、镀锌管只写数值的规格报的是什么：自动识别（默认）、公称口径、外径。
-- 一行是一家企业在一个环境里对一个品名的一次变更；只插入，不改、不删旧行。没有声明过的（没有行）按自动识别。
-- 暂定做法，待确认（需求文档 N-91，PRD 09 第 6.4 节第 14 至 17 项）：按企业加品名、不分来源系统；正式、沙箱各设各的；
-- 保存即生效，effective_at 就是保存的时间；“之后上传”按平台收到这批数据的时间和 effective_at 比。
-- 小表：一家企业两个环境、两个品名，改一次多一行。
-- 现在的声明：uk_spec_writing_declaration_seq 上（企业、环境、品名）里 change_seq 最大的一行；
-- 同一个品名两个人同时改，change_seq 撞上，后到的插不进去。
-- 某一刻生效的声明（规格归一时按平台收到数据的时间问）：idx_spec_writing_declaration_at 上倒着找第一条 effective_at 不晚于那一刻的；
-- 同一个品名的 effective_at 一次比一次晚（由代码保证），所以按它排和按 change_seq 排是一个顺序。
-- 页面按企业列变更记录、按标识倒着翻页：两个环境一起看走 idx_spec_writing_declaration_log，只看一个环境走 idx_spec_writing_declaration_env_log。
CREATE TABLE spec_writing_declaration (
    declaration_id  BIGINT      NOT NULL COMMENT '这次变更的内部标识（雪花）',
    enterprise_id   BIGINT      NOT NULL COMMENT '所属企业',
    env             VARCHAR(16) NOT NULL COMMENT '环境：PROD 正式环境、SANDBOX 沙箱环境',
    product_id      BIGINT      NOT NULL COMMENT '适用的品名，md_product.product_id；现在只有焊管、镀锌管',
    change_seq      INT         NOT NULL COMMENT '这家企业这个环境这个品名的第几次变更，从 1 起；和前三列一起唯一',
    from_writing    VARCHAR(16) NOT NULL COMMENT '变更前的声明：AUTO 自动识别、NOMINAL 公称口径、OUTER_DIAMETER 外径；第一次变更是 AUTO',
    to_writing      VARCHAR(16) NOT NULL COMMENT '变更后的声明，从 effective_at 起生效：AUTO 自动识别、NOMINAL 公称口径、OUTER_DIAMETER 外径',
    effective_at    DATETIME(3) NOT NULL COMMENT '生效时间（东八区），就是保存的时间；平台在这一刻和以后收到的数据用这条声明',
    changed_by      BIGINT      NOT NULL COMMENT '操作人',
    changed_by_name VARCHAR(64) NULL COMMENT '操作人当时的姓名；账号上没有登记姓名时为空',
    created_at      DATETIME(3) NOT NULL COMMENT '写入时间',
    PRIMARY KEY (declaration_id),
    UNIQUE KEY uk_spec_writing_declaration_seq (enterprise_id, env, product_id, change_seq),
    KEY idx_spec_writing_declaration_at (enterprise_id, env, product_id, effective_at),
    KEY idx_spec_writing_declaration_log (enterprise_id, declaration_id),
    KEY idx_spec_writing_declaration_env_log (enterprise_id, env, declaration_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '规格写法声明的变更记录';
