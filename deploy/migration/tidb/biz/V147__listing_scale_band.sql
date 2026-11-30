-- 规模档现行分界值的副本（T-M1-11，PRD 08 第 7.7 节，N-83）：规模档（非钢材）按年销售额分档，分界值由运营在后台调整、须复核，
-- 走规则型变更（内容在 param_rule_effective，只有业务后台和聚合服务的账号读得到）。下游企业填画像时下游业务服务要知道现行的分界值，
-- 所以业务后台在分界值生效时把现行的那一份抄到这张表里，下游业务服务只读这张表，不用给它读全部规则的权限。
-- 表里没有行时用默认的分界值（500、2000、10000 万元）。
-- 不是大表：一种规模档一行，现在只有非钢材一种。按主键点查。
CREATE TABLE listing_scale_band (
    band_key       VARCHAR(32)  NOT NULL COMMENT '哪一种规模档：NON_STEEL 非钢材（按年销售额）',
    boundaries     VARCHAR(200) NOT NULL COMMENT '分界值，万元，从小到大，逗号分开；n 个分界值分成 n+1 档',
    version_no     INT          NOT NULL COMMENT '抄的是规则的第几个生效版本',
    effective_from DATETIME(3)  NOT NULL COMMENT '这一版分界值实际生效的时间',
    updated_at     DATETIME(3)  NOT NULL COMMENT '最近一次抄写的时间',
    PRIMARY KEY (band_key) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '规模档现行分界值的副本';
