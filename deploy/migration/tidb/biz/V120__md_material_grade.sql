-- 材质牌号（T-M1-03，PRD 05 第 3 节 MATERIAL_GRADE，需求 10.2“材质（牌号）”、MD-01、MD-14，PG-O07“材质（牌号）与别名库”）。
-- 一行是一个标准牌号。grade_code 是标准牌号的文字（例如 HRB400E），全平台唯一，建好以后不改：
-- 品名与材质的兼容性规则（md_product_compat.material_code）存的就是这个文字。要换写法就新增一个牌号，把旧写法登记成别名。
-- 钢种（归并）和国标、美标、日标、欧标的对照牌号是给人看的近似对应（MD-14），不参与匹配；参与匹配的词在 md_material_alias。
-- 牌号不挂在品名或大类下面：哪个品名能配哪些牌号由兼容性规则说。非钢材的材质选填（DQ-27），同样登记在这里。
-- 全平台一两千行，不是大表，不分区。
CREATE TABLE md_material_grade (
    grade_id     BIGINT      NOT NULL COMMENT '牌号标识，雪花标识；初始数据用固定的小数字',
    grade_code   VARCHAR(64) NOT NULL COMMENT '标准牌号，建好以后不改',
    steel_family VARCHAR(64) NULL COMMENT '钢种（归并）：这个牌号归到哪个钢种，给人看的文字；没有时为空',
    standard     VARCHAR(64) NULL COMMENT '执行标准；没有登记时为空',
    gb_grade     VARCHAR(64) NULL COMMENT '国标的对照牌号；没有直接对应时为空',
    astm_grade   VARCHAR(64) NULL COMMENT '美标的对照牌号；没有直接对应时为空',
    jis_grade    VARCHAR(64) NULL COMMENT '日标的对照牌号；没有直接对应时为空',
    en_grade     VARCHAR(64) NULL COMMENT '欧标的对照牌号；没有直接对应时为空',
    status       VARCHAR(16) NOT NULL COMMENT 'ENABLED 启用，DISABLED 停用。停用的牌号不再匹配，它的词仍然占着',
    row_version  INT         NOT NULL COMMENT '行的版本号，每次变更（包括只改别名）加 1：用来发现读出来以后被别人改过，和字典版本号不是一回事',
    created_by   BIGINT      NOT NULL COMMENT '新增的人的用户标识；初始数据是 0',
    created_at   DATETIME(3) NOT NULL COMMENT '新增时间，按数据库的时钟',
    updated_by   BIGINT      NOT NULL COMMENT '最后一次变更的人的用户标识',
    updated_at   DATETIME(3) NOT NULL COMMENT '最后一次变更的时间，按数据库的时钟',
    PRIMARY KEY (grade_id) CLUSTERED,
    UNIQUE KEY uk_md_material_grade_code (grade_code)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '材质牌号';
