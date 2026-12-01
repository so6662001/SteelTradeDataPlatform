-- 上传条件规则的版本（T-M2-04；PRD 05 的 UPLOAD_RULE，状态机 SM-09）。
-- 一行是一家企业一种数据类型（销售、库存分别配置，DN-20）的规则的一个版本，草稿也是一行。没有行的企业没有设过条件，全量上传。
-- 规则对本企业的全部来源系统统一生效，不分正式环境和沙箱环境。
-- 小表：只有企业改规则时才多一行，一家企业一种数据类型一年几行到几十行。
-- 某一刻执行哪个版本只看生效时间：生效时间不晚于那一刻的最后一个（草稿没有生效时间）（idx_upload_rule_version_effective）；
-- 页面按企业和数据类型列出版本、按版本号倒着翻页（uk_upload_rule_version_no）；到生效时间的任务按状态和时间找（idx_upload_rule_version_due）。
CREATE TABLE upload_rule_version (
    version_id             BIGINT       NOT NULL COMMENT '版本的内部标识（雪花）',
    enterprise_id          BIGINT       NOT NULL COMMENT '所属企业',
    data_type              VARCHAR(16)  NOT NULL COMMENT '数据类型：SALES 销售、INVENTORY 库存',
    version_no             INT          NULL COMMENT '版本号，按企业和数据类型从 1 起编，保存时才有；从来没有保存过的草稿为空。取消待生效退回草稿的留着原来的号，再保存时换新号，号不复用',
    status                 VARCHAR(16)  NOT NULL COMMENT '状态（SM-09）：DRAFT 草稿、PENDING 待生效、ACTIVE 生效中、RETIRED 已失效',
    open_marker            TINYINT      NULL COMMENT '草稿、待生效时是 1，别的状态是空；和企业、数据类型一起唯一，保证同一种数据类型同时只有一个没定下来的版本',
    conditions             TEXT         NOT NULL COMMENT '条件集合，JSON 数组：每个条件有 mode（INCLUDE 只上传、EXCLUDE 排除）、dim 维度、op 运算、values 取值、labels 取值的名称',
    condition_count        INT          NOT NULL COMMENT '条件的个数；0 是全量上传',
    content_digest         CHAR(64)     NOT NULL COMMENT '条件内容的指纹（SHA-256，十六进制小写），只算判定用得到的部分',
    trial_digest           CHAR(64)     NULL COMMENT '最近一次试算时条件内容的指纹；和 content_digest 一样才算试算过（DN-24：保存前必须试算）',
    trialed_at             DATETIME(3)  NULL COMMENT '最近一次试算的时间',
    rollback_of_version_no INT          NULL COMMENT '内容取自哪个历史版本（回滚生成的草稿才有）；草稿又被改过以后为空',
    change_summary         VARCHAR(2000) NULL COMMENT '变更摘要：相对保存时执行的那个版本增减了哪些条件；保存时才有',
    change_note            VARCHAR(200) NULL COMMENT '保存时填的变更说明',
    effective_at           DATETIME(3)  NULL COMMENT '生效时间（东八区）；保存时才有，取消待生效退回草稿时清空。草稿的这一列一定为空',
    edited_by              BIGINT       NOT NULL COMMENT '修改人：草稿是最近改它的人，保存以后是保存的人',
    edited_by_name         VARCHAR(64)  NULL COMMENT '修改人当时的姓名；账号上没有登记姓名时为空',
    edited_by_role         VARCHAR(32)  NULL COMMENT '修改人当时的角色编码',
    edited_at              DATETIME(3)  NOT NULL COMMENT '修改时间：草稿是最近一次改动的时间，保存以后是保存的时间',
    activated_at           DATETIME(3)  NULL COMMENT '标成生效中的时间。执行哪个版本看 effective_at，不看这一列',
    retired_at             DATETIME(3)  NULL COMMENT '标成已失效的时间',
    created_at             DATETIME(3)  NOT NULL COMMENT '这一行建出来的时间',
    updated_at             DATETIME(3)  NOT NULL COMMENT '最近一次改动的时间',
    PRIMARY KEY (version_id),
    UNIQUE KEY uk_upload_rule_version_open (enterprise_id, data_type, open_marker),
    UNIQUE KEY uk_upload_rule_version_no (enterprise_id, data_type, version_no),
    KEY idx_upload_rule_version_effective (enterprise_id, data_type, effective_at),
    KEY idx_upload_rule_version_due (status, effective_at)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '上传条件规则的版本';
