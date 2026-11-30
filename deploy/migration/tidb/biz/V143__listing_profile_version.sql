-- 企业画像的各个版本（T-M1-11，DN-03，PRD 05 的 LISTING 里画像的那几列）：企业每确认一次画像写一行，只有状态会再变。
-- 申请上架时提交的那一版先是“待审核”，审核通过成为现行的，不通过是“已驳回”；已上架以后每次修改确认直接成为现行的，
-- 前一版变成“已被取代”。
-- 经营大类在这里是这一版申报的清单（快照）；各个大类从什么时候起、到什么时候止算申报了，在 listing_category_declaration 里。
-- 规模档（非钢材）存的是申报时那一档的上下界（万元）：分界值会调整，调整以后按上下界重新归档。
-- 不是大表：一家企业一年改不了几次。只按 (enterprise_id, version) 走主键读。
CREATE TABLE listing_profile_version (
    enterprise_id      BIGINT        NOT NULL COMMENT '下游企业的企业标识',
    version            INT           NOT NULL COMMENT '第几版，从 1 起',
    state              VARCHAR(16)   NOT NULL COMMENT '状态：PENDING 等待审核，EFFECTIVE 现行，SUPERSEDED 已被取代，REJECTED 审核没有通过',
    province_code      VARCHAR(12)   NOT NULL COMMENT '所在地的省级行政区划代码',
    city_code          VARCHAR(12)   NOT NULL COMMENT '所在地的地级行政区划代码',
    category_codes     VARCHAR(2000) NOT NULL COMMENT '这一版申报的经营大类的编码，逗号分开，主营大类排在最前面',
    brand_codes        VARCHAR(2000) NULL     COMMENT '代理品牌的编码，逗号分开；没有选时为空',
    steel_scale_band   VARCHAR(32)   NULL     COMMENT '规模档（钢材，按年销售吨位）；没有申报钢材大类时为空',
    nonsteel_lower_wan INT           NULL     COMMENT '规模档（非钢材，按年销售额）那一档的下界，万元；没有申报非钢材大类时为空',
    nonsteel_upper_wan INT           NULL     COMMENT '规模档（非钢材）那一档的上界，万元；最高一档没有上界，为空',
    coverage           VARCHAR(32)   NOT NULL COMMENT '数据覆盖声明：FULL 全量上传，MAIN_CATEGORY 仅主营大类，DESIGNATED_WAREHOUSE 指定仓库，DESIGNATED_BRAND 指定品牌，MAIN_CATEGORY_AND_WAREHOUSE 仅主营大类、指定仓库，MAIN_CATEGORY_AND_BRAND 仅主营大类、指定品牌',
    provides_price     TINYINT       NULL     COMMENT '确认时是否提供价格数据（跟着价格上传开关）：1 是，0 不是；来源没有接上或只经营非钢材时为空',
    confirmed_by       BIGINT        NOT NULL COMMENT '确认的人的用户标识',
    confirmed_by_name  VARCHAR(64)   NOT NULL COMMENT '确认的人的姓名',
    confirmed_at       DATETIME(3)   NOT NULL COMMENT '企业确认的时间',
    effective_at       DATETIME(3)   NULL     COMMENT '成为现行画像的时间；没有生效过时为空',
    created_at         DATETIME(3)   NOT NULL COMMENT '建立时间',
    updated_at         DATETIME(3)   NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (enterprise_id, version) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '企业画像的各个版本';
