package com.sdp.notify.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.auth.LoginAccount;
import com.sdp.common.auth.LoginSession;
import com.sdp.common.auth.Role;
import com.sdp.common.context.PortalSide;
import com.sdp.common.id.IdGenerator;
import com.sdp.notify.NotifyTables;
import com.sdp.ports.identity.IdentityDirectoryPort;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 集成测试用的辅助：照正式的迁移脚本建 it_notify_ 开头的一套临时表、用各应用的真实账号连业务库，
 * 以及测试里要用的时钟、标识、账号目录。临时表由迁移账号建和删；被测的读写用应用账号。
 */
final class NotifyItDb {

    static final SdpTestEnv ENV = SdpTestEnv.get();

    /** E 线测试用的企业标识段的起点（9500000 至 9509999）。 */
    static final long FIRST_ENTERPRISE = 9_500_000L;

    private static final AtomicLong NEXT_ID = new AtomicLong(System.currentTimeMillis() * 1000);
    private static final AtomicLong NEXT_ENTERPRISE = new AtomicLong(FIRST_ENTERPRISE
            + (System.nanoTime() / 1000) % 5000);

    private static final Map<String, String> SCRIPTS = new LinkedHashMap<>();

    static {
        SCRIPTS.put("notify_template", "V20__notify_template.sql");
        SCRIPTS.put("notify_outbox", "V21__notify_outbox.sql");
        SCRIPTS.put("notify_event", "V22__notify_event.sql");
        SCRIPTS.put("notify_delivery", "V23__notify_delivery.sql");
        SCRIPTS.put("notify_delivery_attempt", "V24__notify_delivery_attempt.sql");
        SCRIPTS.put("notify_send_queue", "V25__notify_send_queue.sql");
        SCRIPTS.put("notify_inbox", "V26__notify_inbox.sql");
    }

    private NotifyItDb() {
    }

    /** 迁移账号连业务库。只用来建表、删表、读回来核对。 */
    static JdbcTemplate admin() {
        ENV.requireUp();
        return as(ENV.tidbAdminAccount());
    }

    /** 某个应用的真实账号连业务库。 */
    static JdbcTemplate as(SdpApp app) {
        return as(app.transactionalAccount());
    }

    static JdbcTemplate as(String account) {
        return new JdbcTemplate(new DriverManagerDataSource(ENV.tidbUrl(SdpDatabase.BIZ), account,
                ENV.tidbPassword(account)));
    }

    static TransactionTemplate transaction(JdbcTemplate jdbc) {
        return new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
    }

    /** 标识：进程里递增，不和别的测试撞。 */
    static IdGenerator ids() {
        return NEXT_ID::incrementAndGet;
    }

    /** 一家没有用过的企业（E 线的段里）。 */
    static long newEnterprise() {
        return FIRST_ENTERPRISE + (NEXT_ENTERPRISE.incrementAndGet() - FIRST_ENTERPRISE) % 10_000;
    }

    /** 照七个迁移脚本建一套临时表，按月分区的补上到下下个月为止的分区。 */
    static NotifyTables create(String tag) {
        NotifyTables standard = NotifyTables.standard();
        NotifyTables tables = NotifyTables.forTest(tag);
        createLike(standard.template(), tables.template());
        createLike(standard.outbox(), tables.outbox());
        createLike(standard.event(), tables.event());
        createLike(standard.delivery(), tables.delivery());
        createLike(standard.attempt(), tables.attempt());
        createLike(standard.sendQueue(), tables.sendQueue());
        createLike(standard.inbox(), tables.inbox());
        return tables;
    }

    static void drop(NotifyTables tables) {
        if (tables == null) {
            return;
        }
        JdbcTemplate admin = admin();
        for (String table : List.of(tables.template(), tables.outbox(), tables.event(), tables.delivery(),
                tables.attempt(), tables.sendQueue(), tables.inbox())) {
            admin.execute("DROP TABLE IF EXISTS " + SdpTestEnv.requireItName(table));
        }
    }

    private static void createLike(String table, String itTable) {
        SdpTestEnv.requireItName(itTable);
        String script = "deploy/migration/tidb/biz/" + SCRIPTS.get(table);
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
        if (!ddl.contains("PARTITION BY")) {
            return;
        }
        // 迁移脚本只带第一个月的分区，后面的由分区维护任务提前建；临时表自己补到下下个月
        YearMonth first = YearMonth.of(2026, 11);
        YearMonth last = YearMonth.now(ZoneId.of("Asia/Shanghai")).plusMonths(2);
        if (last.isBefore(YearMonth.of(2027, 1))) {
            last = YearMonth.of(2027, 1);
        }
        for (YearMonth month = first.plusMonths(1); !month.isAfter(last); month = month.plusMonths(1)) {
            admin.execute(String.format("ALTER TABLE %s ADD PARTITION (PARTITION p%04d%02d VALUES LESS THAN ('%s'))",
                    itTable, month.getYear(), month.getMonthValue(), month.plusMonths(1).atDay(1)));
        }
    }

    // ---------------------------------------------------------------- 账号和会话

    static LoginAccount enterpriseAccount(long userId, long enterpriseId, PortalSide side, String... roleCodes) {
        return new LoginAccount(userId, "it_user_" + userId, "测试用户" + userId, enterpriseId, "测试企业" + enterpriseId,
                "测试企业", Map.of(side, Set.of(roleCodes)));
    }

    static LoginAccount platformAccount(long userId, String... roleCodes) {
        return new LoginAccount(userId, "it_op_" + userId, "平台人员" + userId, null, "平台运营", "平台",
                Map.of(PortalSide.PLATFORM, Set.of(roleCodes)));
    }

    /** 登录会话：账号在这一端带的、认得的角色都生效。 */
    static LoginSession session(LoginAccount account, PortalSide side) {
        Set<Role> roles = EnumSet.noneOf(Role.class);
        for (String code : account.rolesBySide().get(side)) {
            Role.fromCode(code).filter(role -> role.side() == side).ifPresent(roles::add);
        }
        return new LoginSession(account, side, roles, Set.of());
    }

    /** 测试用的账号目录：账号由测试自己放进去；可以让它报错。 */
    static final class FakeDirectory implements IdentityDirectoryPort {

        private final List<LoginAccount> accounts = new ArrayList<>();
        private Supplier<RuntimeException> failure;
        private int calls;

        FakeDirectory add(LoginAccount... more) {
            accounts.addAll(List.of(more));
            return this;
        }

        void failWith(Supplier<RuntimeException> failure) {
            this.failure = failure;
        }

        int calls() {
            return calls;
        }

        @Override
        public List<LoginAccount> listEnterpriseAccounts(long enterpriseId) {
            calls++;
            if (failure != null) {
                throw failure.get();
            }
            return accounts.stream().filter(a -> a.enterpriseId() != null && a.enterpriseId() == enterpriseId)
                    .collect(Collectors.toList());
        }

        @Override
        public List<LoginAccount> listPlatformAccounts() {
            calls++;
            if (failure != null) {
                throw failure.get();
            }
            return accounts.stream().filter(a -> a.enterpriseId() == null).collect(Collectors.toList());
        }
    }

    /** 测试用的时钟：从现在起，由测试往前拨。 */
    static final class TestClock extends Clock {

        private Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
