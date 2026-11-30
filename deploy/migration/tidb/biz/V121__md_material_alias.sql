-- 材质牌号的匹配词表：标准牌号和别名都在这里，一个词一行（T-M1-03，PRD 05 第 3 节 MATERIAL_ALIAS，MD-02：每个标准值可以有多个别名，用于自动匹配）。
-- 企业上传的材质写法归一以后到这里精确查找，找到的那一行指向标准牌号。
-- 归一以后的词全平台不能重复，由唯一键保证：一个写法只能归到一个牌号，两个变更同时抢一个词也由它拦下。
-- 牌号停用以后它的词仍然占着。全平台一两万行，不是大表，不分区。
CREATE TABLE md_material_alias (
    alias_id   BIGINT      NOT NULL COMMENT '雪花标识；初始数据用固定的小数字。同一个牌号的别名按它从小到大就是登记的先后',
    grade_id   BIGINT      NOT NULL COMMENT '这个词指向的标准牌号',
    alias      VARCHAR(64) NOT NULL COMMENT '词的原样',
    alias_norm VARCHAR(64) NOT NULL COMMENT '归一以后的词：全角转半角、去掉空白、转小写',
    kind       VARCHAR(8)  NOT NULL COMMENT 'NAME 标准牌号，ALIAS 别名',
    created_by BIGINT      NOT NULL COMMENT '加进来的人的用户标识；初始数据是 0',
    created_at DATETIME(3) NOT NULL COMMENT '加进来的时间，按数据库的时钟',
    PRIMARY KEY (alias_id) CLUSTERED,
    UNIQUE KEY uk_md_material_alias_norm (alias_norm),
    KEY idx_md_material_alias_grade (grade_id, kind)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '材质牌号的标准写法和别名';
