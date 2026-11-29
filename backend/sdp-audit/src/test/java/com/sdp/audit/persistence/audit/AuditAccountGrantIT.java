package com.sdp.audit.persistence.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.audit.AuditDigest;
import com.sdp.audit.AuditRow;
import com.sdp.audit.ChainStamp;
import com.sdp.audit.QueryAuditRow;
import com.sdp.audit.Stamped;
import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * “只追加”在数据库账号这一道闸上：用每个应用的真实账号连真的 TiDB，
 * 能用审计库的五个应用能追加、不能改、不能删、不能清空；除了业务后台服务都读不了；开放接入网关什么都做不了。
 *
 * <p>先在和正式表结构相同的临时表上真的写、真的试；再对正式的两张表做不留数据的探测，
 * 确认正式表上也是同样的授权（授权是给整个审计库的，正式表不该有例外）。
 */
@SdpIntegrationTest
class AuditAccountGrantIT {

    private static final String LOG_TABLE = "it_audit_grant_log";
    private static final String QUERY_TABLE = "it_audit_grant_query";
    private static final long ENTERPRISE = 9_400_002L;
    /** MySQL 协议里“没有权限”的两个错误号：对表没有这项权限、对列没有这项权限。 */
    private static final Set<Integer> COMMAND_DENIED = Set.of(1142, 1143);

    private static final AtomicLong NEXT_ID = new AtomicLong(System.currentTimeMillis() * 1000);

    private static JdbcTemplate admin;

    @BeforeAll
    static void createTables() {
        admin = AuditItDb.admin();
        AuditItDb.createAuditLogLike(LOG_TABLE);
        AuditItDb.createQueryAuditLike(QUERY_TABLE);
    }

    @AfterAll
    static void dropTables() {
        AuditItDb.drop(LOG_TABLE);
        AuditItDb.drop(QUERY_TABLE);
    }

    private static Stamped<AuditRow> logRow(SdpApp app) {
        long id = NEXT_ID.incrementAndGet();
        LocalDateTime now = LocalDateTime.now(AuditItDb.ZONE).truncatedTo(ChronoUnit.MILLIS);
        AuditRow row = new AuditRow(ENTERPRISE, now.toLocalDate(), id, id, now, "SUCCESS", "LOGIN", "LOGIN", "SYSTEM",
                "SYSTEM", 0L, "it-grant", "", ENTERPRISE, "", "", "账号授权的集成测试", "", "", null, null, null, null,
                "", "", app.artifactId());
        return new Stamped<>(row, new ChainStamp(id, 1L, AuditDigest.GENESIS,
                AuditDigest.of(row, id, 1L, AuditDigest.GENESIS), AuditDigest.VERSION));
    }

    private static Stamped<QueryAuditRow> queryRow(SdpApp app) {
        long id = NEXT_ID.incrementAndGet();
        LocalDateTime now = LocalDateTime.now(AuditItDb.ZONE).truncatedTo(ChronoUnit.MILLIS);
        QueryAuditRow row = new QueryAuditRow(ENTERPRISE, now.toLocalDate(), id, now, "SUCCESS", "DASHBOARD", false,
                "SYSTEM", "SYSTEM", 0L, "it-grant", "", 0L, "", null, "IT", "{}", 0, 0, "", null, "", null, "", "",
                app.artifactId());
        return new Stamped<>(row, new ChainStamp(id, 1L, AuditDigest.GENESIS,
                AuditDigest.of(row, id, 1L, AuditDigest.GENESIS), AuditDigest.VERSION));
    }

    /**
     * @param privilege 库应当说缺的是哪一项权限。写明它，是为了确认拦下来的正是这一项，
     *                  而不是因为别的缘故（比如没有读权限、语句写错）碰巧失败
     */
    private static void assertDenied(String what, String privilege, ThrowingCallable action) {
        assertThatThrownBy(action).as(what).satisfies(error -> {
            Throwable root = error;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            assertThat(root).as(what).isInstanceOf(SQLException.class);
            assertThat(COMMAND_DENIED).as(what + "：应当是没有权限，实际是 " + root.getMessage())
                    .contains(((SQLException) root).getErrorCode());
            assertThat(root.getMessage()).as(what).startsWith(privilege + " command denied");
        });
    }

    @ParameterizedTest
    @EnumSource(value = SdpApp.class, names = "GATEWAY", mode = EnumSource.Mode.EXCLUDE)
    void 能用审计库的应用_能追加_不能改不能删不能清空(SdpApp app) {
        JdbcTemplate jdbc = AuditItDb.as(app);
        Stamped<AuditRow> log = logRow(app);
        Stamped<QueryAuditRow> query = queryRow(app);

        new JdbcAuditLogStore(jdbc, AuditItDb.transaction(jdbc), LOG_TABLE).append(List.of(log));
        new JdbcQueryAuditStore(jdbc, AuditItDb.transaction(jdbc), QUERY_TABLE).append(List.of(query));

        LocalDate today = log.row().auditDate();
        assertThat(AuditItDb.readAuditLog(admin, LOG_TABLE, ENTERPRISE, today, today.plusDays(1)))
                .as(app.artifactId() + " 写的操作审计").contains(log);
        assertThat(AuditItDb.readQueryAudit(admin, QUERY_TABLE, ENTERPRISE, today, today.plusDays(1)))
                .as(app.artifactId() + " 写的查询审计").contains(query);

        for (String table : List.of(LOG_TABLE, QUERY_TABLE)) {
            String who = app.artifactId() + " 对 " + table + " ";
            // 改和删故意不带条件：带了条件，没有读权限的账号会先因为“不能读”被拦下，证明不了“不能改”。
            // 这是临时表，万一授权错了、语句真的执行了，也只动到测试数据
            assertDenied(who + "改", "UPDATE", () -> jdbc.update("UPDATE " + table + " SET outcome = 'FAILURE'"));
            assertDenied(who + "删", "DELETE", () -> jdbc.update("DELETE FROM " + table));
            assertDenied(who + "清空", "DROP", () -> jdbc.execute("TRUNCATE TABLE " + table));
            assertDenied(who + "删表", "DROP", () -> jdbc.execute("DROP TABLE " + table));
            assertDenied(who + "改表", "ALTER", () -> jdbc.execute("ALTER TABLE " + table
                    + " ADD COLUMN x INT NULL"));
            assertDenied(who + "删分区", "ALTER", () -> jdbc.execute("ALTER TABLE " + table
                    + " DROP PARTITION p202611"));
            assertDenied(who + "冲突时覆盖", "UPDATE", () -> jdbc.update("INSERT INTO " + table
                    + " (enterprise_id, audit_date, audit_id) VALUES (?, ?, ?) "
                    + "ON DUPLICATE KEY UPDATE outcome = 'FAILURE'", ENTERPRISE, today, log.row().auditId()));
            assertDenied(who + "替换", "DELETE", () -> jdbc.update("REPLACE INTO " + table
                    + " (enterprise_id, audit_date, audit_id) VALUES (?, ?, ?)", ENTERPRISE, today,
                    log.row().auditId()));
        }
        assertDenied(app.artifactId() + " 在审计库里建表", "CREATE", () -> jdbc.execute(
                "CREATE TABLE it_audit_grant_forbidden (id BIGINT PRIMARY KEY)"));

        // 行还在，一个字没变
        List<Stamped<AuditRow>> after = AuditItDb.readAuditLog(admin, LOG_TABLE, ENTERPRISE, today, today.plusDays(1));
        assertThat(after).contains(log).allMatch(AuditDigest::matchesLog);
    }

    @ParameterizedTest
    @EnumSource(value = SdpApp.class, names = {"PROCESSOR", "AGGREGATOR", "UPSTREAM_API", "DOWNSTREAM_API"})
    void 业务后台以外的应用_读不了审计库(SdpApp app) {
        JdbcTemplate jdbc = AuditItDb.as(app);
        LocalDate today = LocalDate.now(AuditItDb.ZONE);

        for (String table : List.of(LOG_TABLE, QUERY_TABLE)) {
            assertDenied(app.artifactId() + " 读 " + table, "SELECT", () -> jdbc.queryForList("SELECT audit_id FROM " + table
                    + " WHERE enterprise_id = ? AND audit_date = ?", ENTERPRISE, today));
        }
    }

    @Test
    void 业务后台服务能读审计库_审计日志页以后由它查() {
        JdbcTemplate jdbc = AuditItDb.as(SdpApp.BIZ_API);
        Stamped<AuditRow> log = logRow(SdpApp.BIZ_API);
        new JdbcAuditLogStore(jdbc, AuditItDb.transaction(jdbc), LOG_TABLE).append(List.of(log));

        LocalDate today = log.row().auditDate();
        assertThat(AuditItDb.readAuditLog(jdbc, LOG_TABLE, ENTERPRISE, today, today.plusDays(1))).contains(log);
    }

    @Test
    void 开放接入网关的账号_连不上审计库_从业务库绕过去也不行() {
        String account = SdpApp.GATEWAY.transactionalAccount();
        JdbcTemplate direct = AuditItDb.as(account);
        assertThatThrownBy(() -> direct.queryForObject("SELECT 1", Integer.class))
                .as("网关的账号连审计库").hasRootCauseInstanceOf(SQLException.class)
                .rootCause().hasMessageContaining("Access denied");

        JdbcTemplate viaBiz = new JdbcTemplate(new DriverManagerDataSource(
                AuditItDb.ENV.tidbUrl(SdpDatabase.BIZ), account, AuditItDb.ENV.tidbPassword(account)));
        LocalDate today = LocalDate.now(AuditItDb.ZONE);
        for (String table : List.of(LOG_TABLE, QUERY_TABLE, "audit_log", "query_audit")) {
            String qualified = "sdp_audit." + table;
            // 一律用 EXPLAIN：它照样检查权限，但不执行，万一授权错了也不会动到正式表
            assertDenied("网关读 " + table, "SELECT", () -> viaBiz.queryForList("EXPLAIN SELECT audit_id FROM "
                    + qualified + " WHERE enterprise_id = ? AND audit_date = ?", ENTERPRISE, today));
            assertDenied("网关写 " + table, "INSERT", () -> viaBiz.queryForList("EXPLAIN INSERT INTO " + qualified
                    + " (enterprise_id, audit_date, audit_id) VALUES (?, ?, ?)", ENTERPRISE, today, 1L));
            assertDenied("网关改 " + table, "UPDATE", () -> viaBiz.queryForList("EXPLAIN UPDATE " + qualified
                    + " SET outcome = 'X'"));
            assertDenied("网关删 " + table, "DELETE", () -> viaBiz.queryForList("EXPLAIN DELETE FROM " + qualified));
        }
    }

    // ---------------------------------------------------------------- 正式的两张表：不留数据的探测

    @ParameterizedTest
    @EnumSource(value = SdpApp.class, names = "GATEWAY", mode = EnumSource.Mode.EXCLUDE)
    void 正式的两张表上也一样_能追加_不能改不能删(SdpApp app) {
        JdbcTemplate jdbc = AuditItDb.as(app);
        long nobody = -1L;
        LocalDate past = LocalDate.of(2026, 11, 1);

        for (String table : List.of("audit_log", "query_audit")) {
            String who = app.artifactId() + " 对正式的 " + table + " ";
            // 一律用 EXPLAIN：它照样检查权限，但不执行。正式表里不留测试数据，万一授权错了也不会真的改到、删到。
            // 清空（TRUNCATE）没有 EXPLAIN 的写法，不在正式表上试，靠临时表上的结果和下面核对授权的测试
            assertThat(jdbc.queryForList("EXPLAIN INSERT INTO " + table
                    + " (enterprise_id, audit_date, audit_id) VALUES (?, ?, ?)", nobody, past, 1L))
                    .as(who + "追加").isNotEmpty();
            assertDenied(who + "改", "UPDATE", () -> jdbc.queryForList("EXPLAIN UPDATE " + table
                    + " SET outcome = 'X'"));
            assertDenied(who + "删", "DELETE", () -> jdbc.queryForList("EXPLAIN DELETE FROM " + table));
            if (app == SdpApp.BIZ_API) {
                assertThat(jdbc.queryForList("EXPLAIN SELECT audit_id FROM " + table
                        + " WHERE enterprise_id = ? AND audit_date = ?", nobody, past)).as(who + "读").isNotEmpty();
            } else {
                assertDenied(who + "读", "SELECT", () -> jdbc.queryForList("EXPLAIN SELECT audit_id FROM " + table
                        + " WHERE enterprise_id = ? AND audit_date = ?", nobody, past));
            }
        }
    }

    @ParameterizedTest
    @EnumSource(SdpApp.class)
    void 库里实际的授权和设计一致_审计库上最多只有读和追加(SdpApp app) {
        String account = app.transactionalAccount();
        // 账号自己看自己的授权。网关连不上审计库，从业务库连
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                AuditItDb.ENV.tidbUrl(app == SdpApp.GATEWAY ? SdpDatabase.BIZ : SdpDatabase.AUDIT), account,
                AuditItDb.ENV.tidbPassword(account)));

        List<String> onAudit = jdbc.queryForList("SHOW GRANTS", String.class).stream()
                .filter(grant -> grant.contains("sdp_audit") || grant.contains("ON *.*"))
                .map(grant -> grant.toUpperCase(Locale.ROOT)).toList();

        assertThat(onAudit).as(account + " 的全局授权只有 USAGE（什么都不能做）")
                .filteredOn(grant -> grant.contains("ON *.*")).allMatch(grant -> grant.startsWith("GRANT USAGE ON"));
        List<String> auditGrants = onAudit.stream().filter(grant -> grant.contains("SDP_AUDIT")).toList();
        if (app == SdpApp.GATEWAY) {
            assertThat(auditGrants).as("网关在审计库上没有任何授权").isEmpty();
        } else if (app == SdpApp.BIZ_API) {
            assertThat(auditGrants).hasSize(1);
            assertThat(auditGrants.get(0)).startsWith("GRANT SELECT,INSERT ON `SDP_AUDIT`.* TO");
        } else {
            assertThat(auditGrants).hasSize(1);
            assertThat(auditGrants.get(0)).startsWith("GRANT INSERT ON `SDP_AUDIT`.* TO");
        }
    }
}
