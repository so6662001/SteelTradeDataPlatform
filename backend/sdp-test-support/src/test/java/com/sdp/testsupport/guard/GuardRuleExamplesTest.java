package com.sdp.testsupport.guard;

import static com.sdp.testsupport.guard.GuardSamples.AUDIT_LOG;
import static com.sdp.testsupport.guard.GuardSamples.ENTERPRISE;
import static com.sdp.testsupport.guard.GuardSamples.IMPORT_BATCH;
import static com.sdp.testsupport.guard.GuardSamples.SALES_LINE;
import static com.sdp.testsupport.guard.GuardSamples.SALES_LINE_CONF;
import static com.sdp.testsupport.guard.GuardSamples.lint;
import static com.sdp.testsupport.guard.GuardSamples.lintDetail;
import static com.sdp.testsupport.guard.GuardSamples.swap;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * 每条守卫规则一组例子：故意违规的要被拦住，合规的要放行。
 * 这是守卫测试的自测，不要删、不要跳过。加新规则时在这里补例子，否则“每条规则都有例子”这个测试失败。
 */
class GuardRuleExamplesTest {

    private record Example(GuardRule rule, String name, boolean violating, Supplier<List<Violation>> check) {
    }

    private static final SqlGuard SQL = new SqlGuard(GuardSamples.catalog());

    private static final List<Example> EXAMPLES = new ArrayList<>();

    private static void bad(GuardRule rule, String name, Supplier<List<Violation>> check) {
        EXAMPLES.add(new Example(rule, name, true, check));
    }

    private static void good(GuardRule rule, String name, Supplier<List<Violation>> check) {
        EXAMPLES.add(new Example(rule, name, false, check));
    }

    private static Supplier<List<Violation>> sql(String database, String sql) {
        return () -> SQL.check(database, sql, "例子");
    }

    private static Supplier<List<Violation>> ddl(String script) {
        return () -> lintDetail(script);
    }

    static {
        // ---------- 迁移脚本 ----------
        Supplier<List<Violation>> goodTable = ddl(SALES_LINE);

        bad(GuardRule.DDL_FOREIGN_KEY, "建表时带外键", ddl(swap(SALES_LINE, "KEY idx_sku (enterprise_id, sku_id)",
                "CONSTRAINT fk_sku FOREIGN KEY (sku_id) REFERENCES sku (sku_id)")));
        bad(GuardRule.DDL_FOREIGN_KEY, "事后加外键", ddl(SALES_LINE
                + "ALTER TABLE sales_line ADD CONSTRAINT fk_sku FOREIGN KEY (sku_id) REFERENCES sku (sku_id);"));
        good(GuardRule.DDL_FOREIGN_KEY, "不带外键的表", goodTable);

        bad(GuardRule.DDL_TRIGGER, "建触发器", ddl(SALES_LINE
                + "CREATE TRIGGER trg_sales BEFORE INSERT ON sales_line FOR EACH ROW SET NEW.created_at = NOW(3);"));
        good(GuardRule.DDL_TRIGGER, "没有触发器", goodTable);

        bad(GuardRule.DDL_PROCEDURE, "建存储过程", ddl(SALES_LINE + "CREATE PROCEDURE clean_sales() BEGIN DELETE FROM t; END;"));
        bad(GuardRule.DDL_PROCEDURE, "建自定义函数", ddl(SALES_LINE
                + "CREATE DEFINER = 'root'@'%' FUNCTION f(a INT) RETURNS INT RETURN a + 1;"));
        good(GuardRule.DDL_PROCEDURE, "没有存储过程", goodTable);

        bad(GuardRule.DDL_EVENT, "建事件", ddl(SALES_LINE
                + "CREATE EVENT ev_clean ON SCHEDULE EVERY 1 DAY DO DELETE FROM import_batch WHERE status = 'x';"));
        good(GuardRule.DDL_EVENT, "没有事件", goodTable);

        bad(GuardRule.DDL_UNSUPPORTED, "全文索引", ddl(swap(SALES_LINE, "KEY idx_sku (enterprise_id, sku_id)",
                "FULLTEXT KEY ft_doc (doc_no)")));
        bad(GuardRule.DDL_UNSUPPORTED, "MyISAM 引擎", ddl(swap(SALES_LINE, ") DEFAULT CHARSET", ") ENGINE = MyISAM DEFAULT CHARSET")));
        bad(GuardRule.DDL_UNSUPPORTED, "CREATE TABLE ... SELECT", ddl(IMPORT_BATCH
                + "CREATE TABLE import_batch_copy AS SELECT enterprise_id, batch_id FROM import_batch;"));
        bad(GuardRule.DDL_UNSUPPORTED, "CREATE TABLE ... LIKE", ddl(IMPORT_BATCH + "CREATE TABLE import_batch_copy LIKE import_batch;"));
        good(GuardRule.DDL_UNSUPPORTED, "InnoDB 引擎写出来也可以", ddl(swap(SALES_LINE, ") DEFAULT CHARSET", ") ENGINE = InnoDB DEFAULT CHARSET")));

        bad(GuardRule.DDL_CHARSET, "没写字符集", ddl(swap(IMPORT_BATCH, " DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin", "")));
        bad(GuardRule.DDL_CHARSET, "表用了别的字符集", ddl(swap(IMPORT_BATCH, "CHARSET = utf8mb4 COLLATE = utf8mb4_bin", "CHARSET = latin1")));
        bad(GuardRule.DDL_CHARSET, "列用了别的字符集", ddl(swap(IMPORT_BATCH, "VARCHAR(16) NOT NULL", "VARCHAR(16) CHARACTER SET gbk NOT NULL")));
        good(GuardRule.DDL_CHARSET, "utf8mb4", ddl(IMPORT_BATCH));

        bad(GuardRule.DDL_FLOAT, "数量用了 DOUBLE", ddl(swap(SALES_LINE, "qty           DECIMAL(18, 3)", "qty           DOUBLE")));
        bad(GuardRule.DDL_FLOAT, "事后加 FLOAT 列", ddl(SALES_LINE + "ALTER TABLE sales_line ADD COLUMN weight FLOAT NULL;"));
        good(GuardRule.DDL_FLOAT, "数量用 DECIMAL", goodTable);

        bad(GuardRule.DDL_TIME_TYPE, "用 TIMESTAMP", ddl(swap(SALES_LINE, "created_at    DATETIME(3)", "created_at    TIMESTAMP(3)")));
        bad(GuardRule.DDL_TIME_TYPE, "DATETIME 不带毫秒", ddl(swap(SALES_LINE, "created_at    DATETIME(3)", "created_at    DATETIME")));
        bad(GuardRule.DDL_TIME_TYPE, "DATETIME(6)", ddl(SALES_LINE + "ALTER TABLE sales_line ADD COLUMN updated_at DATETIME(6) NULL;"));
        good(GuardRule.DDL_TIME_TYPE, "DATETIME(3) 和 DATE", goodTable);

        bad(GuardRule.DDL_SCOPE, "切到别的库", ddl("USE sdp_biz;\n" + IMPORT_BATCH));
        bad(GuardRule.DDL_SCOPE, "表名带库名", ddl(swap(IMPORT_BATCH, "CREATE TABLE import_batch", "CREATE TABLE sdp_detail.import_batch")));
        bad(GuardRule.DDL_SCOPE, "在迁移里授权", ddl(IMPORT_BATCH + "GRANT SELECT ON import_batch TO 'sdp_upstream'@'%';"));
        bad(GuardRule.DDL_SCOPE, "在迁移里建库", ddl("CREATE DATABASE sdp_other;\n" + IMPORT_BATCH));
        good(GuardRule.DDL_SCOPE, "只动自己库里的表", ddl(IMPORT_BATCH));

        bad(GuardRule.DDL_FILE_NAME, "文件名不带版本号", () -> lint("detail", "import_batch.sql", IMPORT_BATCH, ""));
        bad(GuardRule.DDL_FILE_NAME, "可重复执行的脚本", () -> lint("detail", "R__import_batch.sql", IMPORT_BATCH, ""));
        bad(GuardRule.DDL_FILE_NAME, "版本号重复", () -> MigrationLint.check(MigrationCatalog.builder()
                .script("detail", "V2__import_batch.sql", IMPORT_BATCH)
                .script("detail", "V2__sales_line.sql", SALES_LINE).partitionsConf(SALES_LINE_CONF).build()));
        good(GuardRule.DDL_FILE_NAME, "不同的库各自编号", () -> MigrationLint.check(MigrationCatalog.builder()
                .script("detail", "V1__import_batch.sql", IMPORT_BATCH)
                .script("biz", "V1__enterprise.sql", ENTERPRISE).build()));

        bad(GuardRule.BIG_PRIMARY_KEY, "主键不以企业标识开头", ddl(swap(IMPORT_BATCH,
                "PRIMARY KEY (enterprise_id, batch_id) CLUSTERED", "PRIMARY KEY (batch_id, enterprise_id) CLUSTERED")));
        bad(GuardRule.BIG_PRIMARY_KEY, "主键没写 CLUSTERED", ddl(swap(IMPORT_BATCH,
                "PRIMARY KEY (enterprise_id, batch_id) CLUSTERED", "PRIMARY KEY (enterprise_id, batch_id)")));
        bad(GuardRule.BIG_PRIMARY_KEY, "主键是 NONCLUSTERED", ddl(swap(IMPORT_BATCH,
                "PRIMARY KEY (enterprise_id, batch_id) CLUSTERED", "PRIMARY KEY (enterprise_id, batch_id) NONCLUSTERED")));
        bad(GuardRule.BIG_PRIMARY_KEY, "没有主键", ddl(swap(IMPORT_BATCH,
                "status        VARCHAR(16) NOT NULL,\n    PRIMARY KEY (enterprise_id, batch_id) CLUSTERED", "status        VARCHAR(16) NOT NULL")));
        bad(GuardRule.BIG_PRIMARY_KEY, "业务库的表声明成大表以后也要守规矩", () -> lint("biz", "V1__mapping.sql",
                "-- sdp:big-table 企业物料映射，约 4000 万行\n" + swap(IMPORT_BATCH,
                        "PRIMARY KEY (enterprise_id, batch_id) CLUSTERED", "PRIMARY KEY (batch_id) CLUSTERED"), ""));
        good(GuardRule.BIG_PRIMARY_KEY, "企业标识开头的聚簇主键", ddl(IMPORT_BATCH));
        good(GuardRule.BIG_PRIMARY_KEY, "只有单列主键的用 AUTO_RANDOM", ddl("""
                CREATE TABLE quarantine_row (
                    row_id        BIGINT       NOT NULL AUTO_RANDOM,
                    enterprise_id BIGINT       NOT NULL,
                    reason        VARCHAR(256) NOT NULL,
                    PRIMARY KEY (row_id) CLUSTERED
                ) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
                """));
        good(GuardRule.BIG_PRIMARY_KEY, "业务库的小表不受大表规则约束", () -> lint("biz", "V1__dict.sql", """
                CREATE TABLE dict_item (
                    item_id BIGINT      NOT NULL,
                    code    VARCHAR(32) NOT NULL,
                    PRIMARY KEY (item_id)
                ) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
                """, ""));
        bad(GuardRule.BIG_PRIMARY_KEY, "明细库的表不能靠注释从大表里拿掉", ddl("""
                -- sdp:small-table 每个来源系统一行，最多几十行
                CREATE TABLE source_system (
                    system_code VARCHAR(32) NOT NULL,
                    PRIMARY KEY (system_code)
                ) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
                """));

        bad(GuardRule.BIG_AUTO_INCREMENT, "大表用自增", ddl(swap(IMPORT_BATCH,
                "batch_id      BIGINT      NOT NULL", "batch_id      BIGINT      NOT NULL AUTO_INCREMENT")));
        good(GuardRule.BIG_AUTO_INCREMENT, "行标识由应用生成", ddl(IMPORT_BATCH));

        bad(GuardRule.BIG_TIME_LEADING_INDEX, "索引以时间列开头", ddl(swap(SALES_LINE,
                "KEY idx_sku (enterprise_id, sku_id)", "KEY idx_created (created_at, enterprise_id)")));
        bad(GuardRule.BIG_TIME_LEADING_INDEX, "事后建以日期开头的索引", ddl(SALES_LINE
                + "CREATE INDEX idx_date ON sales_line (biz_date, enterprise_id);"));
        bad(GuardRule.BIG_TIME_LEADING_INDEX, "主键以日期开头", ddl(swap(SALES_LINE,
                "PRIMARY KEY (enterprise_id, biz_date, line_id) CLUSTERED", "PRIMARY KEY (biz_date, enterprise_id, line_id) CLUSTERED")));
        good(GuardRule.BIG_TIME_LEADING_INDEX, "时间列排在企业标识后面", ddl(swap(SALES_LINE,
                "KEY idx_sku (enterprise_id, sku_id)", "KEY idx_created (enterprise_id, created_at)")));

        bad(GuardRule.BIG_TOO_MANY_INDEXES, "第 4 个二级索引", ddl(SALES_LINE
                + "ALTER TABLE sales_line ADD INDEX idx_a (enterprise_id, qty), ADD INDEX idx_b (enterprise_id, line_id);"));
        good(GuardRule.BIG_TOO_MANY_INDEXES, "正好 3 个", ddl(SALES_LINE
                + "ALTER TABLE sales_line ADD INDEX idx_a (enterprise_id, qty);"));
        good(GuardRule.BIG_TOO_MANY_INDEXES, "删掉一个再加一个", ddl(SALES_LINE
                + "ALTER TABLE sales_line ADD INDEX idx_a (enterprise_id, qty);\n"
                + "DROP INDEX idx_sku ON sales_line;\n"
                + "CREATE INDEX idx_b ON sales_line (enterprise_id, line_id);"));

        bad(GuardRule.PARTITION_KEY_COLUMNS, "唯一键不含分区列", ddl(swap(SALES_LINE,
                "UNIQUE KEY uk_doc (enterprise_id, doc_no, biz_date)", "UNIQUE KEY uk_doc (enterprise_id, doc_no)")));
        bad(GuardRule.PARTITION_KEY_COLUMNS, "主键不含分区列", ddl(swap(SALES_LINE,
                "PRIMARY KEY (enterprise_id, biz_date, line_id) CLUSTERED", "PRIMARY KEY (enterprise_id, line_id) CLUSTERED")));
        good(GuardRule.PARTITION_KEY_COLUMNS, "主键和唯一键都含分区列", goodTable);

        bad(GuardRule.PARTITION_FORM, "MAXVALUE 分区", ddl(swap(SALES_LINE,
                "PARTITION p202602 VALUES LESS THAN ('2026-03-01')", "PARTITION pmax VALUES LESS THAN (MAXVALUE)")));
        bad(GuardRule.PARTITION_FORM, "分区名不是 pYYYYMM", ddl(swap(SALES_LINE, "PARTITION p202602", "PARTITION p2026_02")));
        bad(GuardRule.PARTITION_FORM, "上界不是下个月一号", ddl(swap(SALES_LINE, "'2026-03-01'", "'2026-03-15'")));
        bad(GuardRule.PARTITION_FORM, "按 HASH 分区", ddl(swap(IMPORT_BATCH, "utf8mb4_bin;",
                "utf8mb4_bin PARTITION BY HASH (enterprise_id) PARTITIONS 16;")));
        bad(GuardRule.PARTITION_FORM, "RANGE 里套函数", ddl(swap(swap(swap(SALES_LINE, "RANGE COLUMNS (biz_date)", "RANGE (TO_DAYS(biz_date))"),
                "('2026-02-01')", "(740000)"), "('2026-03-01')", "(740031)")));
        good(GuardRule.PARTITION_FORM, "按业务日期的月分区", goodTable);

        bad(GuardRule.PARTITION_REGISTERED, "分区表没有登记", () -> lint("detail", "V1__sales_line.sql", SALES_LINE, ""));
        bad(GuardRule.PARTITION_REGISTERED, "登记的表不存在", () -> lint("detail", "V1__import_batch.sql", IMPORT_BATCH, SALES_LINE_CONF));
        bad(GuardRule.PARTITION_REGISTERED, "登记的表不是分区表", () -> lint("detail", "V1__import_batch.sql", IMPORT_BATCH,
                "sdp_detail.import_batch 3 14 archive -\n"));
        good(GuardRule.PARTITION_REGISTERED, "登记了", () -> lint("detail", "V1__sales_line.sql", SALES_LINE,
                "# 注释行不算\n\n" + SALES_LINE_CONF));

        bad(GuardRule.ENCRYPTED_COLUMN, "明细库里明文的单价", ddl(swap(SALES_LINE,
                "price_enc     VARBINARY(64)  NULL", "unit_price    DECIMAL(18, 4) NULL")));
        bad(GuardRule.ENCRYPTED_COLUMN, "明细库里明文的金额", ddl(SALES_LINE + "ALTER TABLE sales_line ADD COLUMN amount DECIMAL(18, 2) NULL;"));
        bad(GuardRule.ENCRYPTED_COLUMN, "加密列太短", ddl(swap(SALES_LINE, "VARBINARY(64)", "VARBINARY(32)")));
        bad(GuardRule.ENCRYPTED_COLUMN, "加密列不是 VARBINARY", ddl(swap(SALES_LINE, "VARBINARY(64) ", "VARCHAR(128) ")));
        bad(GuardRule.ENCRYPTED_COLUMN, "给加密列建索引", ddl(swap(SALES_LINE,
                "KEY idx_sku (enterprise_id, sku_id)", "KEY idx_price (enterprise_id, price_enc)")));
        good(GuardRule.ENCRYPTED_COLUMN, "密文列不建索引", goodTable);

        // ---------- SQL 文本 ----------
        String goodQuery = "SELECT line_id, sku_id, qty, price_enc FROM sales_line "
                + "WHERE enterprise_id = ? AND biz_date >= ? AND biz_date < ? ORDER BY biz_date, line_id LIMIT 201";

        bad(GuardRule.SQL_SELECT_STAR, "SELECT *", sql("biz", "SELECT * FROM enterprise WHERE enterprise_id = ?"));
        bad(GuardRule.SQL_SELECT_STAR, "别名.*", sql("biz", "SELECT e.* FROM enterprise e WHERE e.enterprise_id = ?"));
        bad(GuardRule.SQL_SELECT_STAR, "分析库也不许", sql("fact", "SELECT * FROM fact_sales WHERE biz_date = ?"));
        good(GuardRule.SQL_SELECT_STAR, "列出要取的列", sql("biz", "SELECT enterprise_id, name FROM enterprise WHERE enterprise_id = ?"));
        good(GuardRule.SQL_SELECT_STAR, "COUNT(*) 不算", sql("biz", "SELECT COUNT(*) FROM enterprise WHERE name = ?"));
        good(GuardRule.SQL_SELECT_STAR, "乘法不算", sql("biz", "SELECT enterprise_id, 2 * 3 FROM enterprise WHERE enterprise_id = ?"));

        bad(GuardRule.SQL_OFFSET, "OFFSET", sql("biz", "SELECT enterprise_id, name FROM enterprise ORDER BY enterprise_id LIMIT 20 OFFSET 4000"));
        bad(GuardRule.SQL_OFFSET, "LIMIT m, n", sql("biz", "SELECT enterprise_id, name FROM enterprise ORDER BY enterprise_id LIMIT #{offset}, #{size}"));
        good(GuardRule.SQL_OFFSET, "键集分页", sql("biz", "SELECT enterprise_id, name FROM enterprise WHERE enterprise_id > ? ORDER BY enterprise_id LIMIT 21"));

        bad(GuardRule.SQL_BIG_ENTERPRISE, "查大表不带企业标识", sql("detail",
                "SELECT line_id, qty FROM sales_line WHERE biz_date >= ? AND biz_date < ?"));
        bad(GuardRule.SQL_BIG_ENTERPRISE, "企业标识只出现在查询列里", sql("detail",
                "SELECT enterprise_id, batch_id FROM import_batch WHERE status = ?"));
        bad(GuardRule.SQL_BIG_ENTERPRISE, "企业标识用范围而不是等值", sql("detail",
                "SELECT enterprise_id, batch_id FROM import_batch WHERE enterprise_id > ?"));
        bad(GuardRule.SQL_BIG_ENTERPRISE, "条件写在了别的表上", sql("detail",
                "SELECT b.batch_id FROM import_batch b JOIN source_system s ON s.code = b.status WHERE s.enterprise_id = ?"));
        bad(GuardRule.SQL_BIG_ENTERPRISE, "更新大表不带企业标识", sql("detail", "UPDATE import_batch SET status = ? WHERE batch_id = ?"));
        bad(GuardRule.SQL_BIG_ENTERPRISE, "删除大表不带条件", sql("detail", "DELETE FROM import_batch LIMIT 1000"));
        good(GuardRule.SQL_BIG_ENTERPRISE, "等值条件", sql("detail", "SELECT batch_id, status FROM import_batch WHERE enterprise_id = ? AND status = ?"));
        good(GuardRule.SQL_BIG_ENTERPRISE, "IN 条件", sql("detail", "SELECT batch_id, status FROM import_batch WHERE enterprise_id IN (?, ?, ?)"));
        good(GuardRule.SQL_BIG_ENTERPRISE, "带别名", sql("detail", "SELECT b.batch_id FROM import_batch b WHERE b.enterprise_id = #{enterpriseId}"));
        good(GuardRule.SQL_BIG_ENTERPRISE, "写入不需要条件", sql("detail", "INSERT INTO import_batch (enterprise_id, batch_id, status) VALUES (?, ?, ?)"));
        good(GuardRule.SQL_BIG_ENTERPRISE, "小表不要求", sql("biz", "SELECT enterprise_id, name FROM enterprise WHERE name = ?"));

        bad(GuardRule.SQL_BIG_DATE_RANGE, "分区表不带业务日期", sql("detail",
                "SELECT line_id, qty FROM sales_line WHERE enterprise_id = ? AND sku_id = ?"));
        bad(GuardRule.SQL_BIG_DATE_RANGE, "只有下界", sql("detail",
                "SELECT line_id, qty FROM sales_line WHERE enterprise_id = ? AND biz_date >= ?"));
        bad(GuardRule.SQL_BIG_DATE_RANGE, "删除分区表的数据也要带日期", sql("detail",
                "DELETE FROM sales_line WHERE enterprise_id = ? AND doc_no = ? LIMIT 1000"));
        good(GuardRule.SQL_BIG_DATE_RANGE, "上下界都有", sql("detail", goodQuery));
        good(GuardRule.SQL_BIG_DATE_RANGE, "BETWEEN", sql("detail",
                "SELECT line_id, qty FROM sales_line WHERE enterprise_id = ? AND biz_date BETWEEN ? AND ?"));
        good(GuardRule.SQL_BIG_DATE_RANGE, "某一天", sql("detail",
                "UPDATE sales_line SET qty = ? WHERE enterprise_id = ? AND biz_date = ? AND line_id = ?"));
        good(GuardRule.SQL_BIG_DATE_RANGE, "键集分页的行比较算一侧的界", sql("detail",
                "SELECT biz_date, line_id, qty FROM sales_line WHERE enterprise_id = ? AND biz_date >= ? "
                        + "AND (biz_date, line_id) < (?, ?) ORDER BY biz_date DESC, line_id DESC LIMIT 51"));

        bad(GuardRule.SQL_BIG_JOIN, "两张大表关联", sql("detail",
                "SELECT l.line_id, b.status FROM sales_line l JOIN import_batch b ON b.enterprise_id = l.enterprise_id "
                        + "WHERE l.enterprise_id = ? AND b.enterprise_id = ? AND l.biz_date = ?"));
        bad(GuardRule.SQL_BIG_JOIN, "逗号连接", sql("detail",
                "SELECT l.line_id, b.status FROM sales_line l, import_batch b "
                        + "WHERE l.enterprise_id = ? AND b.enterprise_id = ? AND l.biz_date = ?"));
        bad(GuardRule.SQL_BIG_JOIN, "子查询里是另一张大表", sql("detail",
                "SELECT batch_id FROM import_batch WHERE enterprise_id = ? AND batch_id IN "
                        + "(SELECT line_id FROM sales_line WHERE enterprise_id = ? AND biz_date = ?)"));
        good(GuardRule.SQL_BIG_JOIN, "只查一张大表", sql("detail", goodQuery));

        bad(GuardRule.SQL_BIG_DELETE, "一条语句删一家企业一个月的数据", sql("detail",
                "DELETE FROM sales_line WHERE enterprise_id = ? AND biz_date >= ? AND biz_date < ?"));
        bad(GuardRule.SQL_BIG_DELETE, "不分区的大表也一样", sql("detail", "DELETE FROM import_batch WHERE enterprise_id = ? AND status = ?"));
        good(GuardRule.SQL_BIG_DELETE, "带 LIMIT 分批删", sql("detail",
                "DELETE FROM sales_line WHERE enterprise_id = ? AND biz_date >= ? AND biz_date < ? LIMIT 1000"));
        good(GuardRule.SQL_BIG_DELETE, "LIMIT 用参数", sql("detail",
                "DELETE FROM import_batch WHERE enterprise_id = #{enterpriseId} AND status = #{status} LIMIT #{batchSize}"));
        good(GuardRule.SQL_BIG_DELETE, "小表不要求", sql("biz", "DELETE FROM enterprise WHERE enterprise_id = ?"));

        bad(GuardRule.SQL_UNSUPPORTED, "LOCK IN SHARE MODE", sql("biz", "SELECT name FROM enterprise WHERE enterprise_id = ? LOCK IN SHARE MODE"));
        bad(GuardRule.SQL_UNSUPPORTED, "SKIP LOCKED", sql("biz", "SELECT name FROM enterprise WHERE enterprise_id = ? FOR UPDATE SKIP LOCKED"));
        bad(GuardRule.SQL_UNSUPPORTED, "SQL_CALC_FOUND_ROWS", sql("biz", "SELECT SQL_CALC_FOUND_ROWS name FROM enterprise LIMIT 10"));
        bad(GuardRule.SQL_UNSUPPORTED, "调存储过程", sql("biz", "CALL refresh_enterprise(?)"));
        bad(GuardRule.SQL_UNSUPPORTED, "锁表", sql("biz", "LOCK TABLES enterprise WRITE"));
        bad(GuardRule.SQL_UNSUPPORTED, "串行化隔离级别", sql("biz", "SET TRANSACTION ISOLATION LEVEL SERIALIZABLE"));
        good(GuardRule.SQL_UNSUPPORTED, "FOR UPDATE 可以用", sql("biz", "SELECT name FROM enterprise WHERE enterprise_id = ? FOR UPDATE"));

        bad(GuardRule.SQL_DOLLAR_PLACEHOLDER, "${} 拼排序列", sql("biz", "SELECT enterprise_id, name FROM enterprise ORDER BY ${orderBy}"));
        good(GuardRule.SQL_DOLLAR_PLACEHOLDER, "#{} 传值", sql("biz", "SELECT enterprise_id, name FROM enterprise WHERE name = #{name}"));
        good(GuardRule.SQL_DOLLAR_PLACEHOLDER, "MyBatis-Plus 的条件构造器", sql("biz",
                "SELECT enterprise_id, name FROM enterprise ${ew.customSqlSegment}"));

        bad(GuardRule.SQL_DYNAMIC_TABLE, "表名用 ${} 拼", sql("detail", "SELECT line_id FROM ${table} WHERE enterprise_id = #{id}"));
        bad(GuardRule.SQL_DYNAMIC_TABLE, "Java 里拼表名", () -> SQL.checkAll(SqlSourceScanner.scanJava("X.java", "detail", """
                class X {
                    String sql(String table) {
                        return "SELECT line_id FROM " + table + " WHERE enterprise_id = ?";
                    }
                }
                """)));
        good(GuardRule.SQL_DYNAMIC_TABLE, "表名直接写出来", sql("detail", "SELECT batch_id FROM import_batch WHERE enterprise_id = ?"));
        good(GuardRule.SQL_DYNAMIC_TABLE, "测试要换表名的用 DEFAULT_TABLE 常量", () -> SQL.checkAll(SqlSourceScanner.scanJava("X.java", "detail", """
                class X {
                    private static final String DEFAULT_TABLE = "import_batch";
                    private final String table = DEFAULT_TABLE;
                    String sql() {
                        return "SELECT batch_id FROM " + table + " WHERE enterprise_id = ?";
                    }
                }
                """)));
        good(GuardRule.SQL_DYNAMIC_TABLE, "通用的批量写入工具拼的是写入目标", sql(null, "INSERT INTO __expr__ (a, b) VALUES (?, ?)"));

        bad(GuardRule.SQL_ENCRYPTED_COMPUTE, "对密文求和", sql("detail",
                "SELECT SUM(price_enc) FROM sales_line WHERE enterprise_id = ? AND biz_date = ?"));
        bad(GuardRule.SQL_ENCRYPTED_COMPUTE, "拿密文做条件", sql("detail",
                "SELECT line_id FROM sales_line WHERE enterprise_id = ? AND biz_date = ? AND price_enc > ?"));
        bad(GuardRule.SQL_ENCRYPTED_COMPUTE, "按密文排序", sql("detail",
                "SELECT line_id FROM sales_line WHERE enterprise_id = ? AND biz_date = ? ORDER BY price_enc"));
        bad(GuardRule.SQL_ENCRYPTED_COMPUTE, "密文乘数量", sql("detail",
                "SELECT price_enc * qty FROM sales_line WHERE enterprise_id = ? AND biz_date = ?"));
        good(GuardRule.SQL_ENCRYPTED_COMPUTE, "取出来在应用里解密", sql("detail", goodQuery));
        good(GuardRule.SQL_ENCRYPTED_COMPUTE, "价格清除：把密文列置空", sql("detail",
                "UPDATE sales_line SET price_enc = NULL WHERE enterprise_id = ? AND biz_date = ? AND line_id = ?"));
        good(GuardRule.SQL_ENCRYPTED_COMPUTE, "判断有没有价格", sql("detail",
                "SELECT line_id FROM sales_line WHERE enterprise_id = ? AND biz_date = ? AND price_enc IS NOT NULL"));

        bad(GuardRule.SQL_AUDIT_APPEND_ONLY, "改审计记录", sql("audit", "UPDATE audit_log SET action = ? WHERE enterprise_id = ? AND log_id = ?"));
        bad(GuardRule.SQL_AUDIT_APPEND_ONLY, "删审计记录", sql("audit", "DELETE FROM audit_log WHERE enterprise_id = ? AND log_id = ? LIMIT 1"));
        good(GuardRule.SQL_AUDIT_APPEND_ONLY, "追加", sql("audit", "INSERT INTO audit_log (enterprise_id, log_id, action) VALUES (?, ?, ?)"));
        good(GuardRule.SQL_AUDIT_APPEND_ONLY, "查询", sql("audit", "SELECT log_id, action FROM audit_log WHERE enterprise_id = ? AND log_id = ?"));
        good(GuardRule.SQL_AUDIT_APPEND_ONLY, "别的库可以更新", sql("detail", "UPDATE import_batch SET status = ? WHERE enterprise_id = ? AND batch_id = ?"));

        bad(GuardRule.SQL_GENERIC_MAPPER, "明细库的 Mapper 继承 BaseMapper", mapper("detail",
                "@Mapper public interface SalesLineMapper extends BaseMapper<SalesLineRow> { }"));
        bad(GuardRule.SQL_GENERIC_MAPPER, "审计库的 Mapper 继承 BaseMapper", mapper("audit",
                "@Mapper\npublic interface AuditLogMapper\n        extends BaseMapper<AuditLogRow> {\n}"));
        bad(GuardRule.SQL_GENERIC_MAPPER, "数据池结果库用通用的服务基类", mapper("pool",
                "class BoardResultStore extends ServiceImpl<BoardResultMapper, BoardResultRow> { }"));
        good(GuardRule.SQL_GENERIC_MAPPER, "明细库的 Mapper 只写明确的 SQL", mapper("detail", """
                @Mapper
                public interface ImportBatchMapper {
                    // 不继承 BaseMapper<ImportBatchRow>
                    @Select("SELECT status FROM import_batch WHERE enterprise_id = #{enterpriseId} AND batch_id = #{batchId}")
                    String status(long enterpriseId, long batchId);
                }
                """));
        good(GuardRule.SQL_GENERIC_MAPPER, "业务库的 Mapper 可以继承 BaseMapper", mapper("biz",
                "@Mapper public interface EnterpriseMapper extends BaseMapper<EnterpriseRow> { }"));
    }

    private static Supplier<List<Violation>> mapper(String database, String source) {
        return () -> {
            List<SqlSourceScanner.JavaSource> files = List.of(new SqlSourceScanner.JavaSource(
                    "x/persistence/" + database + "/XMapper.java", database, source));
            List<Violation> violations = new ArrayList<>(SQL.checkMapperTypes(files));
            violations.addAll(SQL.checkAll(SqlSourceScanner.scanJava(files.get(0).where(), database, source)));
            return violations;
        };
    }

    @TestFactory
    Stream<DynamicTest> 故意违规的例子被拦住_合规的例子放行() {
        return EXAMPLES.stream().map(example -> DynamicTest.dynamicTest(
                example.rule().name() + (example.violating() ? " 违规：" : " 合规：") + example.name(), () -> {
                    List<Violation> violations = example.check().get();
                    if (example.violating()) {
                        assertThat(violations).as("应当报出 %s", example.rule()).extracting(Violation::rule)
                                .contains(example.rule());
                    } else {
                        assertThat(violations).as("合规的例子不应当有任何违规").isEmpty();
                    }
                }));
    }

    @Test
    void 每条规则都有违规的例子和合规的例子() {
        Set<GuardRule> withBad = EXAMPLES.stream().filter(Example::violating).map(Example::rule).collect(Collectors.toSet());
        Set<GuardRule> withGood = EXAMPLES.stream().filter(e -> !e.violating()).map(Example::rule).collect(Collectors.toSet());
        // 执行计划的三条规则要连真的数据库，例子在 ExplainGuardIT 里
        Set<GuardRule> planRules = ExplainGuardIT.RULES_WITH_EXAMPLES;
        assertThat(planRules).allMatch(rule -> rule.name().startsWith("PLAN_"));
        Set<GuardRule> all = EnumSet.allOf(GuardRule.class);
        all.removeAll(planRules);
        assertThat(withBad).as("有违规例子的规则").containsExactlyInAnyOrderElementsOf(all);
        assertThat(withGood).as("有合规例子的规则").containsExactlyInAnyOrderElementsOf(all);
        assertThat(EnumSet.allOf(GuardRule.class).stream().filter(rule -> rule.name().startsWith("PLAN_")))
                .as("执行计划的规则都在 ExplainGuardIT 里有例子").allMatch(planRules::contains);
    }

    @Test
    void 违规信息里写了规则和出处_开发的人看得懂() {
        List<Violation> violations = SQL.check("detail", "SELECT * FROM sales_line", "SalesLineMapper.xml#findAll");
        assertThat(violations).extracting(Violation::rule).contains(GuardRule.SQL_SELECT_STAR,
                GuardRule.SQL_BIG_ENTERPRISE, GuardRule.SQL_BIG_DATE_RANGE);
        assertThat(violations.get(0).toString()).contains("SalesLineMapper.xml#findAll").contains("不写 SELECT *");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> Violation.assertNone(violations))
                .isInstanceOf(AssertionError.class).hasMessageContaining("architecture.md").hasMessageContaining("SQL_BIG_ENTERPRISE");
    }
}
