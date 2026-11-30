-- 接入应用（T-M2-01；PRD 05 的 ACCESS_APP，状态机 SM-06）。一个应用对应一家企业在一个环境里的一个来源系统。
-- 小表：一家企业在一个环境里最多二十个应用。密钥不在这张表里，在 access_app_secret。
-- 网关按 app_key 点查（唯一索引）；页面按企业和环境列出（唯一索引 uk_access_app_source 的前两列）；
-- 到时间结束并行期的任务按状态和并行期结束时间找（idx_access_app_rotation）。
CREATE TABLE access_app (
    app_id               BIGINT       NOT NULL COMMENT '应用的内部标识（雪花）',
    enterprise_id        BIGINT       NOT NULL COMMENT '所属企业',
    env                  VARCHAR(16)  NOT NULL COMMENT '环境：PROD 正式环境、SANDBOX 沙箱环境',
    app_key              VARCHAR(32)  NOT NULL COMMENT '应用标识，ERP 放在 X-App-Key 里；正式环境以 hy 开头，沙箱以 sbx 开头',
    app_name             VARCHAR(64)  NOT NULL COMMENT '应用名称',
    source_system        VARCHAR(32)  NOT NULL COMMENT '来源系统编码，例如 SRC-HQ',
    source_system_name   VARCHAR(64)  NOT NULL COMMENT '来源系统的名称',
    status               VARCHAR(16)  NOT NULL COMMENT '状态（SM-06）：ENABLED 启用、ROTATING 轮换中、DISABLED 已停用',
    ip_whitelist_enabled TINYINT      NOT NULL DEFAULT 0 COMMENT 'IP 白名单开没开：1 开、0 没开',
    ip_whitelist         VARCHAR(1024) NOT NULL DEFAULT '' COMMENT 'IP 白名单，规范写法，逗号隔开，最多 20 条',
    rotation_ends_at     DATETIME(3)  NULL COMMENT '并行期到什么时候（不含这一刻）；只有轮换中有',
    disabled_by          VARCHAR(16)  NULL COMMENT '谁停用的：ENTERPRISE 企业、OPERATOR 平台；只有已停用有',
    app_version          BIGINT       NOT NULL COMMENT '版本号，从 1 起，每改一次加 1；网关的缓存按它失效',
    created_by           BIGINT       NOT NULL COMMENT '创建人',
    created_at           DATETIME(3)  NOT NULL COMMENT '创建时间',
    updated_at           DATETIME(3)  NOT NULL COMMENT '最近一次改动的时间',
    PRIMARY KEY (app_id),
    UNIQUE KEY uk_access_app_key (app_key),
    UNIQUE KEY uk_access_app_source (enterprise_id, env, source_system),
    KEY idx_access_app_rotation (status, rotation_ends_at)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '接入应用';
