package com.sdp.audit.persistence.audit;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.guard.GuardRule;
import com.sdp.testsupport.guard.MigrationCatalog;
import com.sdp.testsupport.guard.MigrationLint;
import com.sdp.testsupport.guard.SqlGuard;
import com.sdp.testsupport.guard.SqlSourceScanner;
import com.sdp.testsupport.guard.SqlSourceScanner.JavaSource;
import com.sdp.testsupport.guard.TableDef;
import com.sdp.testsupport.guard.Violation;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * “审计库只追加”在代码这一道闸上有没有落到这个模块头上。
 * 仓库级的守卫测试（sdp-test-support 的 RepoGuardTest）已经在扫全部模块；这里确认它扫得到本模块的文件、
 * 认得这两张表，再补几条文本检查看不到的（批量写入的语句是运行时拼的）。
 */
class AuditAppendOnlyGuardTest {

    private static final Path REPO = SdpTestEnv.get().repoRoot();
    private static final MigrationCatalog CATALOG = MigrationCatalog.load(REPO.resolve("deploy/migration/tidb"));
    private static final SqlGuard GUARD = new SqlGuard(CATALOG);

    @Test
    void 两张审计表都按大表建_按月分区_登记了分区维护() {
        for (String name : List.of("audit_log", "query_audit")) {
            TableDef table = CATALOG.table("audit", name).orElseThrow();
            assertThat(table.big()).as(name + " 算大表").isTrue();
            assertThat(table.primaryKey()).containsExactly("enterprise_id", "audit_date", "audit_id");
            assertThat(table.primaryKeyClustered()).isTrue();
            assertThat(table.partitioned()).isTrue();
            assertThat(table.partitionColumn()).isEqualTo("audit_date");
            assertThat(table.secondaryIndexCount()).isLessThanOrEqualTo(3);
            assertThat(CATALOG.registeredPartitionTables()).contains("sdp_audit." + name);
        }
        Violation.assertNone(MigrationLint.check(CATALOG));
    }

    @Test
    void 守卫扫得到本模块访问审计库的文件_没有违规() {
        List<JavaSource> files = SqlSourceScanner.persistenceJavaFiles(REPO.resolve("backend")).stream()
                .filter(file -> file.where().startsWith("sdp-audit/")).toList();

        assertThat(files).extracting(JavaSource::where).anyMatch(where -> where.endsWith("JdbcAuditLogStore.java"))
                .anyMatch(where -> where.endsWith("JdbcQueryAuditStore.java"))
                .anyMatch(where -> where.endsWith("AppendOnlyTable.java"));
        assertThat(files).allMatch(file -> "audit".equals(file.database()));
        Violation.assertNone(GUARD.checkMapperTypes(files));
        for (JavaSource file : files) {
            Violation.assertNone(GUARD.checkAll(SqlSourceScanner.scanJava(file.where(), file.database(),
                    file.source())));
        }
    }

    @Test
    void 有人往本模块里写改审计表删审计表的语句_守卫拦得住() {
        String where = "sdp-audit/src/main/java/com/sdp/audit/persistence/audit/Bad.java";
        for (String sql : List.of(
                "UPDATE audit_log SET outcome = ? WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ?",
                "DELETE FROM audit_log WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ? LIMIT 100",
                "UPDATE query_audit SET hit_cells = ? WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ?",
                "DELETE FROM query_audit WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ? LIMIT 100",
                "REPLACE INTO audit_log (enterprise_id, audit_date, audit_id) VALUES (?, ?, ?)",
                "TRUNCATE TABLE query_audit")) {
            String source = "class Bad { void run() { jdbcTemplate.update(\"" + sql + "\"); } }";

            List<Violation> violations = GUARD.checkAll(SqlSourceScanner.scanJava(where, "audit", source));

            assertThat(violations).as(sql).extracting(Violation::rule).contains(GuardRule.SQL_AUDIT_APPEND_ONLY);
        }
    }

    @Test
    void 查审计表不带企业标识或者不带日期范围_守卫拦得住() {
        assertThat(GUARD.check("audit", "SELECT audit_id FROM audit_log WHERE audit_date >= ? AND audit_date < ?",
                "x")).extracting(Violation::rule).contains(GuardRule.SQL_BIG_ENTERPRISE);
        assertThat(GUARD.check("audit", "SELECT audit_id FROM query_audit WHERE enterprise_id = ?", "x"))
                .extracting(Violation::rule).contains(GuardRule.SQL_BIG_DATE_RANGE);
        // 只带“被操作的企业”不算：主键的第一列是操作主体的企业
        assertThat(GUARD.check("audit", "SELECT audit_id FROM audit_log WHERE target_enterprise_id = ? "
                + "AND audit_date >= ? AND audit_date < ?", "x"))
                .extracting(Violation::rule).contains(GuardRule.SQL_BIG_ENTERPRISE);
        Violation.assertNone(GUARD.check("audit", "SELECT audit_id FROM audit_log WHERE enterprise_id = ? "
                + "AND target_enterprise_id = ? AND audit_date >= ? AND audit_date < ? "
                + "ORDER BY audit_date DESC, audit_id DESC LIMIT 51", "x"));
    }

    /**
     * 批量写入的语句是运行时拼的，文本检查看不到，所以直接看源码：
     * 不许用“主键冲突时覆盖”（那就是改，还要 UPDATE 权限），不许用“冲突时忽略”（链上的序号会被悄悄跳过）。
     */
    @Test
    void 写审计表只用单纯的追加_不用冲突时覆盖_不用冲突时忽略() throws IOException {
        Path dir = REPO.resolve("backend/sdp-audit/src/main/java/com/sdp/audit");
        Pattern forbidden = Pattern.compile("onDuplicateKeyUpdate\\s*\\(|ignoreDuplicates\\s*\\(|\\.execute\\s*\\("
                + "|\"\\s*(UPDATE|DELETE|REPLACE|TRUNCATE|ALTER|DROP)\\b", Pattern.CASE_INSENSITIVE);
        try (var files = Files.walk(dir)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file, StandardCharsets.UTF_8);
                assertThat(forbidden.matcher(source).find()).as(file.getFileName().toString()).isFalse();
            }
        }
    }

    @Test
    void 查询审计表没有放结果的列_没有小数列() {
        TableDef table = CATALOG.table("audit", "query_audit").orElseThrow();

        assertThat(table.columns().values()).extracting(TableDef.Column::type)
                .allMatch(type -> List.of("BIGINT", "INT", "TINYINT", "DATE", "DATETIME", "VARCHAR", "CHAR", "TEXT")
                        .contains(type.toUpperCase()));
        assertThat(table.columns().keySet())
                .noneMatch(name -> name.contains("result") || name.contains("value") || name.contains("price_")
                        || name.contains("amount") || name.contains("qty"));
    }
}
