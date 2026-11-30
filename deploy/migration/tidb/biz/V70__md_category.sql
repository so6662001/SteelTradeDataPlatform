-- 大类（T-M1-01，PRD 05 第 3 节 CATEGORY，需求 10.2、10.4，US-O10、US-O12，PG-O07）。
-- 大类是权限边界（MD-32）：厂家的资格、下游申报的经营大类都按大类。非钢材按产品门类各自是一个大类，
-- 不设笼统的“非钢材”大类，所以“是不是钢材”单独一列，不从名称或计量类型推出来。
-- category_code 是给别的模块引用大类用的稳定编码，建好以后不改；名称可以改。
-- 计量类型建好以后不改（MD-18：计量类型由主数据决定，已有数据后不能改）。
-- ER 里的 min_pool_size（品类有效池的最小规模）没有建列：PRD 08 用平台参数，由参数中心管。
-- 全平台十来行到几十行，不是大表，不分区。
CREATE TABLE md_category (
    category_id   BIGINT      NOT NULL COMMENT '大类标识，雪花标识；初始数据用固定的小数字',
    category_code VARCHAR(32) NOT NULL COMMENT '大类编码，大写字母、数字、下划线，建好以后不改',
    name          VARCHAR(32) NOT NULL COMMENT '大类名称',
    steel         TINYINT(1)  NOT NULL COMMENT '是不是钢材：1 是，0 不是',
    measure_type  VARCHAR(16) NOT NULL COMMENT '计量类型：TONNAGE 按吨位，QUANTITY 按数量。钢材只能按吨位',
    accepted      TINYINT(1)  NOT NULL COMMENT '在不在受理范围内：1 在，0 不在',
    target_depth  TINYINT     NOT NULL COMMENT '目标标准化深度，2 到 5',
    sort_no       INT         NOT NULL COMMENT '排序号，小的在前',
    status        VARCHAR(16) NOT NULL COMMENT 'ENABLED 启用，DISABLED 停用',
    row_version   INT         NOT NULL COMMENT '行的版本号，每次变更加 1：用来发现读出来以后被别人改过，和字典版本号不是一回事',
    created_by    BIGINT      NOT NULL COMMENT '新增的人的用户标识；初始数据是 0',
    created_at    DATETIME(3) NOT NULL COMMENT '新增时间，按数据库的时钟',
    updated_by    BIGINT      NOT NULL COMMENT '最后一次变更的人的用户标识',
    updated_at    DATETIME(3) NOT NULL COMMENT '最后一次变更的时间，按数据库的时钟',
    PRIMARY KEY (category_id) CLUSTERED,
    UNIQUE KEY uk_md_category_code (category_code),
    UNIQUE KEY uk_md_category_name (name)
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '大类';
