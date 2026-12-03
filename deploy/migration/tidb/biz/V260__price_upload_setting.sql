-- 价格上传设置（T-M2-05；PRD 04 的 SM-11，02 的 US-D14、US-D15，05 的 UPLOAD_SETTING；需求 DN-70 至 DN-78）。
-- 一家下游经销企业一行：开没开价格上传、披露用途、上传范围、价格口径默认值。企业一级的设置，不分环境、不分来源系统（DN-70）。
-- 没有行就是关闭（价格上传默认关闭）；第一次开启时插入，以后只更新，不删。关闭以后范围和口径留着，再开启时带出来。
-- 范围四个维度各存一个 JSON 字符串数组，空数组表示这个维度不限；存的是编码：
--   大类编码 md_category.category_code、品名编码、品牌编码（字典下发给 ERP 的写法，也就是 md_product.product_id、md_brand.brand_id 的十进制写法）、
--   ERP 自己的仓库编码 warehouseCode。和上传条件规则（upload_rule_version）里用的是同一套编码。
-- 小表：一家企业至多一行。读写都按主键 enterprise_id 点查；改设置是带版本号和原状态条件的更新，两个人同时改只有一个改得动。
CREATE TABLE price_upload_setting (
    enterprise_id        BIGINT      NOT NULL COMMENT '所属企业',
    status               VARCHAR(16) NOT NULL COMMENT '状态（SM-11）：OFF 关闭、ON_SHARE 开启·参与披露、ON_SELF 开启·仅自查与对标',
    scope_categories     TEXT        NOT NULL COMMENT '上传范围的大类：JSON 字符串数组，元素是 category_code；空数组表示不限',
    scope_products       TEXT        NOT NULL COMMENT '上传范围的品名：JSON 字符串数组，元素是品名编码（品名标识的十进制写法）；空数组表示不限',
    scope_mills          TEXT        NOT NULL COMMENT '上传范围的品牌（生产厂家）：JSON 字符串数组，元素是品牌编码（品牌标识的十进制写法）；空数组表示不限',
    scope_warehouses     TEXT        NOT NULL COMMENT '上传范围的仓库：JSON 字符串数组，元素是 ERP 的仓库编码；空数组表示不限',
    default_tax_included TINYINT     NOT NULL COMMENT '价格口径默认值：是否含税，1 含税、0 不含税',
    default_price_term   VARCHAR(16) NOT NULL COMMENT '价格口径默认值：价格条件，EX_WAREHOUSE 仓库自提价、DELIVERED 送到价',
    default_weight_mode  VARCHAR(16) NOT NULL COMMENT '价格口径默认值：计重方式，THEORETICAL 理计、SCALE 磅计',
    terms_confirmed_at   DATETIME(3) NULL COMMENT '最近一次开启时确认《价格数据授权条款》的时间（东八区）',
    opened_at            DATETIME(3) NULL COMMENT '最近一次开启的时间；关闭以后保留',
    opened_by            BIGINT      NULL COMMENT '最近一次开启的操作人',
    opened_by_name       VARCHAR(64) NULL COMMENT '最近一次开启的操作人当时的姓名；账号上没有登记姓名时为空',
    closed_at            DATETIME(3) NULL COMMENT '最近一次关闭的时间；开启着的时候为空',
    setting_version      BIGINT      NOT NULL COMMENT '版本号，从 1 起，每变更一次加 1；更新时比着它',
    created_at           DATETIME(3) NOT NULL COMMENT '写入时间',
    updated_at           DATETIME(3) NOT NULL COMMENT '最近一次变更的时间',
    PRIMARY KEY (enterprise_id)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '价格上传设置';
