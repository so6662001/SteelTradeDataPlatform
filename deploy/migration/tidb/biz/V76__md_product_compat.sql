-- 品名与材质的兼容性规则（T-M1-01，MD-13，PRD 05 第 3 节 PRODUCT 与 MATERIAL_GRADE 的“适用材质”，PG-O07“兼容性规则”）。
-- 一行是“这个品名配这个材质，合法还是不合法；不合法时这一行数据怎么处理”，用于映射推荐和质量校验。
-- 材质存标准牌号的文字（例如 HRB400E）：材质字典由 T-M1-03 做，到时用标准牌号对到这里。
-- 规格取值范围这一批只是给人看的文字，不参与判定；结构化的范围要等规格属性模板（T-M1-02）。
-- 同一个品名、同一个牌号最多一条合法的、一条不合法的（不合法的那条说的是超出规格范围时怎么处理）。
CREATE TABLE md_product_compat (
    compat_id     BIGINT       NOT NULL COMMENT '规则标识，雪花标识；初始数据用固定的小数字',
    product_id    BIGINT       NOT NULL COMMENT '品名标识',
    material_code VARCHAR(64)  NOT NULL COMMENT '材质的标准牌号',
    verdict       VARCHAR(16)  NOT NULL COMMENT '判定：LEGAL 合法组合，ILLEGAL 不合法组合',
    spec_range    VARCHAR(200) NULL COMMENT '规格取值范围的说明；不限规格时为空',
    handling      VARCHAR(32)  NOT NULL COMMENT '不符合时的处理：NONE 不处理（合法组合），FAIL_ROW 该行校验失败，TO_MAPPING_QUEUE 规格置空进待映射队列',
    created_by    BIGINT       NOT NULL COMMENT '新增的人的用户标识；初始数据是 0',
    created_at    DATETIME(3)  NOT NULL COMMENT '新增时间，按数据库的时钟',
    PRIMARY KEY (compat_id) CLUSTERED,
    UNIQUE KEY uk_md_product_compat (product_id, material_code, verdict)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '品名与材质的兼容性规则';
