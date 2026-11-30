-- 分段字典（T-M1-02，MD-19、MD-25，PRD 05 第 3 节 BAND_DICT，PV-79）。
-- V0.12 以后只对型材、建材、其他品类起作用；管材、板材不分段，没有这里的行。
-- 一个品名的一个维度一套分段，带版本号和生效日期：每次变更新增一个版本，旧版本留着（历史数据按当时生效的版本展示，PV-91）。
-- 三张表放在一个脚本里的原因同 V110。
--
-- md_dim_band_scheme：一套分段的头。查“某品名某维度现行的那一套”走唯一键 (product_id, dim_id, version_no)。
CREATE TABLE md_dim_band_scheme (
    scheme_id      BIGINT      NOT NULL COMMENT '雪花标识；初始数据用固定的小数字',
    product_id     BIGINT      NOT NULL COMMENT '品名标识',
    dim_id         BIGINT      NOT NULL COMMENT '维度标识，同 md_dimension_template_dim.dim_id',
    band_kind      VARCHAR(16) NOT NULL COMMENT '怎么分段：CUT 按数值的分段点（规格取写法里的第一个数），GROUP 把规格逐个归到段，RATIO 按“实际单重 ÷ 理论单重”的比值（公斤段，MD-25）',
    version_no     INT         NOT NULL COMMENT '第几版，从 1 起，一个品名的一个维度里连续增加',
    effective_date DATE        NOT NULL COMMENT '生效日期',
    status         VARCHAR(16) NOT NULL COMMENT 'ACTIVE 现行，RETIRED 已经被新版本取代',
    created_by     BIGINT      NOT NULL COMMENT '提交这一版的人；初始数据为 0',
    created_at     DATETIME(3) NOT NULL COMMENT '这一版生效的时间，按数据库的时钟',
    PRIMARY KEY (scheme_id) CLUSTERED,
    UNIQUE KEY uk_md_dim_band_scheme_version (product_id, dim_id, version_no)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '分段字典：一个品名一个维度的一版分段';

-- md_dim_band：一套分段里的一段。数值段左闭右开，首段、末段是开口的（PV-79）：下界为空是“以下”，上界为空是“以上”。
CREATE TABLE md_dim_band (
    band_id     BIGINT        NOT NULL COMMENT '雪花标识；初始数据用固定的小数字',
    scheme_id   BIGINT        NOT NULL COMMENT '属于哪一套分段',
    seq         INT           NOT NULL COMMENT '显示时排第几，从 1 起',
    name        VARCHAR(64)   NOT NULL COMMENT '段的显示名称',
    lower_bound DECIMAL(14,4) NULL COMMENT '下界（含）；开口的首段、按规格归组的段为空',
    upper_bound DECIMAL(14,4) NULL COMMENT '上界（不含）；开口的末段、按规格归组的段为空',
    PRIMARY KEY (band_id) CLUSTERED,
    UNIQUE KEY uk_md_dim_band_seq (scheme_id, seq)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '分段字典里的段';

-- md_dim_band_member：按规格归组的段里有哪些规格。一个规格在一套分段里只属于一段，由主键保证。
CREATE TABLE md_dim_band_member (
    scheme_id BIGINT      NOT NULL COMMENT '属于哪一套分段',
    match_key VARCHAR(64) NOT NULL COMMENT '规格统一写法以后的样子，和 md_dim_std_value.match_key 同一种写法',
    spec_code VARCHAR(64) NOT NULL COMMENT '规格的标准写法',
    band_id   BIGINT      NOT NULL COMMENT '归到哪一段',
    PRIMARY KEY (scheme_id, match_key) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '分段字典里按规格归组的段的成员';
