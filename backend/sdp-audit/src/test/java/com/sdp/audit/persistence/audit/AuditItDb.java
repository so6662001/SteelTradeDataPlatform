package com.sdp.audit.persistence.audit;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.audit.AuditRow;
import com.sdp.audit.ChainStamp;
import com.sdp.audit.QueryAuditRow;
import com.sdp.audit.Stamped;
import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 集成测试用的审计库辅助：照正式的迁移脚本建 it_audit_ 开头的临时表、用各应用的真实账号连库、把写进去的行读回来。
 * 临时表由迁移账号建和删；被测的写入用应用账号。
 */
final class AuditItDb {

    static final SdpTestEnv ENV = SdpTestEnv.get();
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private static final String AUDIT_LOG_SCRIPT = "deploy/migration/tidb/audit/V1__audit_log.sql";
    private static final String QUERY_AUDIT_SCRIPT = "deploy/migration/tidb/audit/V2__query_audit.sql";

    private AuditItDb() {
    }

    /** 迁移账号连审计库。只用来建表、删表、读回来核对。 */
    static JdbcTemplate admin() {
        ENV.requireUp();
        return as(ENV.tidbAdminAccount());
    }

    /** 某个应用的真实账号连审计库。 */
    static JdbcTemplate as(SdpApp app) {
        return as(app.transactionalAccount());
    }

    static JdbcTemplate as(String account) {
        return new JdbcTemplate(new DriverManagerDataSource(ENV.tidbUrl(SdpDatabase.AUDIT), account,
                ENV.tidbPassword(account)));
    }

    static TransactionTemplate transaction(JdbcTemplate jdbc) {
        return new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
    }

    /** 照 audit_log 的迁移脚本建一张临时表，并补上到下下个月为止的月分区。 */
    static void createAuditLogLike(String itTable) {
        createLike(AUDIT_LOG_SCRIPT, "audit_log", itTable);
    }

    static void createQueryAuditLike(String itTable) {
        createLike(QUERY_AUDIT_SCRIPT, "query_audit", itTable);
    }

    static void drop(String itTable) {
        admin().execute("DROP TABLE IF EXISTS " + SdpTestEnv.requireItName(itTable));
    }

    private static void createLike(String script, String table, String itTable) {
        SdpTestEnv.requireItName(itTable);
        String ddl;
        try {
            ddl = Files.readString(ENV.repoRoot().resolve(script), StandardCharsets.UTF_8)
                    .replaceAll("(?m)^\\s*--.*$", "").trim().replaceAll(";$", "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String head = "CREATE TABLE " + table + " (";
        assertThat(ddl).as(script + " 应当只有一条建表语句").contains(head).doesNotContain(";");
        JdbcTemplate admin = admin();
        admin.execute("DROP TABLE IF EXISTS " + itTable);
        admin.execute(ddl.replace(head, "CREATE TABLE " + itTable + " ("));
        // 迁移脚本只带第一个月的分区，后面的由分区维护任务提前建；临时表自己补到下下个月
        YearMonth first = YearMonth.of(2026, 11);
        YearMonth last = YearMonth.now(ZONE).plusMonths(2);
        if (last.isBefore(YearMonth.of(2027, 1))) {
            last = YearMonth.of(2027, 1);
        }
        for (YearMonth month = first.plusMonths(1); !month.isAfter(last); month = month.plusMonths(1)) {
            admin.execute(String.format("ALTER TABLE %s ADD PARTITION (PARTITION p%04d%02d VALUES LESS THAN ('%s'))",
                    itTable, month.getYear(), month.getMonthValue(), month.plusMonths(1).atDay(1)));
        }
    }

    // ---------------------------------------------------------------- 读回来

    /** 读回一家企业一段日期里的操作审计，按写入的先后。 */
    static List<Stamped<AuditRow>> readAuditLog(JdbcTemplate jdbc, String table, long enterpriseId, LocalDate from,
            LocalDate to) {
        return jdbc.query("SELECT " + String.join(", ", JdbcAuditLogStore.COLUMNS) + " FROM " + table
                + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ? ORDER BY audit_date, audit_id",
                AUDIT_LOG_MAPPER, enterpriseId, from, to);
    }

    static List<Stamped<QueryAuditRow>> readQueryAudit(JdbcTemplate jdbc, String table, long enterpriseId,
            LocalDate from, LocalDate to) {
        return jdbc.query("SELECT " + String.join(", ", JdbcQueryAuditStore.COLUMNS) + " FROM " + table
                + " WHERE enterprise_id = ? AND audit_date >= ? AND audit_date < ? ORDER BY audit_date, audit_id",
                QUERY_AUDIT_MAPPER, enterpriseId, from, to);
    }

    static final RowMapper<Stamped<AuditRow>> AUDIT_LOG_MAPPER = (rs, rowNum) -> new Stamped<>(new AuditRow(
            rs.getLong("enterprise_id"), rs.getObject("audit_date", LocalDate.class), rs.getLong("audit_id"),
            rs.getLong("op_id"), rs.getObject("occurred_at", LocalDateTime.class), rs.getString("outcome"),
            rs.getString("category"), rs.getString("action"), rs.getString("actor_type"),
            rs.getString("actor_side"), rs.getLong("actor_user_id"), rs.getString("actor_name"),
            rs.getString("actor_roles"), rs.getLong("target_enterprise_id"), rs.getString("object_type"),
            rs.getString("object_id"), rs.getString("summary"), rs.getString("reason"), rs.getString("ref_no"),
            rs.getString("before_value"), rs.getString("after_value"), integer(rs, "error_code"),
            rs.getString("failure_reason"), rs.getString("request_id"), rs.getString("client_ip"),
            rs.getString("app_name")), stamp(rs));

    static final RowMapper<Stamped<QueryAuditRow>> QUERY_AUDIT_MAPPER = (rs, rowNum) -> new Stamped<>(
            new QueryAuditRow(rs.getLong("enterprise_id"), rs.getObject("audit_date", LocalDate.class),
                    rs.getLong("audit_id"), rs.getObject("occurred_at", LocalDateTime.class),
                    rs.getString("outcome"), rs.getString("channel"), rs.getInt("includes_price") == 1,
                    rs.getString("actor_type"), rs.getString("actor_side"), rs.getLong("actor_user_id"),
                    rs.getString("actor_name"), rs.getString("actor_roles"), rs.getLong("buyer_id"),
                    rs.getString("member_version"), integer(rs, "param_version"), rs.getString("view_code"),
                    rs.getString("conditions"), rs.getInt("hit_cells"), rs.getInt("masked_cells"),
                    rs.getString("masked_breakdown"), integer(rs, "export_rows"), rs.getString("export_no"),
                    integer(rs, "error_code"), rs.getString("request_id"), rs.getString("client_ip"),
                    rs.getString("app_name")), stamp(rs));

    private static ChainStamp stamp(ResultSet rs) throws SQLException {
        return new ChainStamp(rs.getLong("chain_id"), rs.getLong("chain_seq"), rs.getString("prev_digest"),
                rs.getString("row_digest"), rs.getInt("digest_version"));
    }

    private static Integer integer(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
