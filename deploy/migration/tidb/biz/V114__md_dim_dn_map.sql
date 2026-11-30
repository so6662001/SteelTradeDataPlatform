-- 公称口径与外径对照表（T-M1-02，MD-38，PRD 08 第 3.3 节）。按公称口径归一的品名（焊管、镀锌管）共用。
-- 一个公称口径有一行标准外径（STD_OD，建了以后不能改），若干行企业常报的外径写法（OD），若干行英制或俗称（INCH）。
-- 上报的外径和某一行外径相差不超过“外径匹配容差”就归到那个公称口径；容差是平台参数 ingest.outerDiameterToleranceMm，不存在这里。
-- 一个外径、一种叫法只能对到一个公称口径：match_key 全表唯一（外径以 OD: 开头，叫法以 IN: 开头）。
-- 十几个公称口径、几十行；整张表读出来写成主键上的一段范围。
CREATE TABLE md_dim_dn_map (
    map_id     BIGINT        NOT NULL COMMENT '雪花标识；初始数据用固定的小数字',
    dn_code    VARCHAR(16)   NOT NULL COMMENT '公称口径的标准写法，如 DN50',
    entry_kind VARCHAR(16)   NOT NULL COMMENT 'STD_OD 标准外径，OD 企业常报的外径写法，INCH 英制或俗称',
    match_key  VARCHAR(40)   NOT NULL COMMENT '匹配用的写法：外径是 OD: 加去掉末尾的 0 的数；叫法是 IN: 加去掉空白、统一写法以后的叫法',
    entry_text VARCHAR(32)   NOT NULL COMMENT '显示的写法，如 60.3、2寸',
    num_value  DECIMAL(10,3) NULL COMMENT '外径的数值，毫米；叫法为空',
    created_by BIGINT        NOT NULL COMMENT '提交新增的人；初始数据为 0',
    created_at DATETIME(3)   NOT NULL COMMENT '生效时间，按数据库的时钟',
    PRIMARY KEY (map_id) CLUSTERED,
    UNIQUE KEY uk_md_dim_dn_map_key (match_key),
    KEY idx_md_dim_dn_map_dn (dn_code)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '公称口径与外径对照表';
