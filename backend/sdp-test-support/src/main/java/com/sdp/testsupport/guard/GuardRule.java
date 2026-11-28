package com.sdp.testsupport.guard;

/**
 * 守卫测试检查的规则。每一条在 GuardRuleExamplesTest（文本检查）或 ExplainGuardIT（执行计划）里
 * 都有一个故意违规的例子和一个合规的例子；加新规则时必须同时补例子，否则 GuardRuleExamplesTest 失败。
 */
public enum GuardRule {

    // 迁移脚本
    DDL_FOREIGN_KEY("不用外键"),
    DDL_TRIGGER("不用触发器"),
    DDL_PROCEDURE("不用存储过程、自定义函数"),
    DDL_EVENT("不用事件"),
    DDL_UNSUPPORTED("只用 TiDB 支持的写法：不用全文索引、空间索引、非 InnoDB 引擎、CREATE TABLE ... SELECT"),
    DDL_CHARSET("建表写明 utf8mb4 字符集"),
    DDL_FLOAT("不用 FLOAT、DOUBLE，数量和金额用 DECIMAL"),
    DDL_TIME_TYPE("时间用 DATETIME(3)，日期用 DATE；不用 TIMESTAMP、TIME、YEAR 和别的精度"),
    DDL_SCOPE("迁移脚本只动自己的库：不切库、不建库、不带库名、不建账号、不授权"),
    DDL_FILE_NAME("迁移脚本的文件名是 V<版本号>__<说明>.sql，同一个库里版本号不重复"),
    BIG_PRIMARY_KEY("大表用聚簇主键，以 enterprise_id 开头（只有单列主键的用 AUTO_RANDOM）"),
    BIG_AUTO_INCREMENT("大表不用自增值"),
    BIG_TIME_LEADING_INDEX("大表的主键和索引不以时间列开头"),
    BIG_TOO_MANY_INDEXES("每张大表的二级索引不超过 3 个"),
    PARTITION_KEY_COLUMNS("分区表的主键和唯一键必须包含分区列"),
    PARTITION_FORM("分区的写法：RANGE COLUMNS 单列，分区名 pYYYYMM，上界是下个月的第一天，不建 MAXVALUE 分区"),
    PARTITION_REGISTERED("按月分区的表要在 deploy/migration/tidb/partitions.conf 登记，登记的表必须存在"),
    ENCRYPTED_COLUMN("加密列（列名以 _enc 结尾）是 VARBINARY，不建索引；明细库不出现明文的价格、金额列"),

    // SQL 文本
    SQL_SELECT_STAR("不写 SELECT *"),
    SQL_OFFSET("列表不用 OFFSET 翻页，用键集分页"),
    SQL_BIG_ENTERPRISE("访问大表必须带 enterprise_id 条件"),
    SQL_BIG_DATE_RANGE("访问按月分区的表必须带业务日期范围"),
    SQL_BIG_JOIN("大表与大表不在 SQL 里关联"),
    SQL_BIG_DELETE("删除大表的数据要带 LIMIT 分批删（或者整分区处理），不写一条删很多行的语句"),
    SQL_UNSUPPORTED("不用 TiDB 不支持、不生效或依赖间隙锁的写法"),
    SQL_DOLLAR_PLACEHOLDER("Mapper 里不用 ${} 拼 SQL"),
    SQL_DYNAMIC_TABLE("查询、更新、删除的表名直接写在 SQL 里，不在运行时拼"),
    SQL_ENCRYPTED_COMPUTE("加密列不参与 SQL 计算、比较、排序"),
    SQL_AUDIT_APPEND_ONLY("审计库只追加，不更新、不删除"),
    SQL_GENERIC_MAPPER("明细库、审计库、数据池结果库的 Mapper 不继承 BaseMapper：通用方法生成的 SQL 不带企业标识，守卫检查也看不到"),

    // 执行计划
    PLAN_FULL_SCAN("执行计划不出现全表扫描、全索引扫描"),
    PLAN_PARTITION_ALL("执行计划必须做了分区裁剪"),
    PLAN_SCAN_BUDGET("扫描行数不超过预算");

    private final String description;

    GuardRule(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }
}
