-- 经营大类申报（T-M1-11，DN-129，PRD 05 的 CATEGORY_DECLARATION）：一家下游企业的画像各版里申报的经营大类，
-- 每个大类从什么时候起、到什么时候止算申报了。
-- 新的一版画像生效时：新一版里的大类各写一行，从生效那一刻起；上一版里也有的大类，旧的那一行在这一刻结束、由新行接上；
-- 上一版有、新一版去掉的大类，旧的那一行到下一个数据池调整周期的起始日才结束（去掉的自下一个周期起生效）。
-- 某一时刻企业申报了哪些大类：effective_from <= 那一刻，而且 effective_to 为空或者晚于那一刻。
-- 准入通过、还没有上架过的企业在这里没有行，它的申报以准入申请里申报的大类为准（downstream_admission_category）。
-- 不是大表：一家企业十来个大类、几个版本。都按企业标识走主键读。
CREATE TABLE listing_category_declaration (
    enterprise_id  BIGINT      NOT NULL COMMENT '下游企业的企业标识',
    category_code  VARCHAR(32) NOT NULL COMMENT '经营大类的编码',
    version        INT         NOT NULL COMMENT '画像的第几版申报的',
    is_main        TINYINT     NOT NULL COMMENT '在这一版里是不是主营大类：1 是，0 不是',
    effective_from DATETIME(3) NOT NULL COMMENT '从什么时候起算申报了',
    effective_to   DATETIME(3) NULL     COMMENT '到什么时候止（不含）；还在生效时为空',
    created_at     DATETIME(3) NOT NULL COMMENT '建立时间',
    updated_at     DATETIME(3) NOT NULL COMMENT '最近一次修改的时间',
    PRIMARY KEY (enterprise_id, category_code, version) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '经营大类申报';
