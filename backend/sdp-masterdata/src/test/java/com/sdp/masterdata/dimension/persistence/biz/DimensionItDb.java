package com.sdp.masterdata.dimension.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpDatabase;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.id.IdGenerator;
import com.sdp.masterdata.category.DefaultCategoryDirectory;
import com.sdp.masterdata.category.persistence.biz.JdbcCategoryStore;
import com.sdp.masterdata.dimension.DefaultDimensionDirectory;
import com.sdp.masterdata.dimension.DimensionAdminService;
import com.sdp.masterdata.dimension.DimensionChangeContext;
import com.sdp.masterdata.dimension.DimensionChangeService;
import com.sdp.masterdata.dimension.DimensionEvent;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpTestEnv;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 集成测试用的一套“统计维度、分段与取值表”：照正式的迁移脚本（V110 至 V117）建 it_dim_ 开头的临时表，
 * 灌进 V118 的初始数据。被测的组件用业务后台服务的真实账号（sdp_biz）连库，十一张表全部指到临时表上，不动正式的表。
 * 临时表由迁移账号建和删。
 *
 * <p>品名、模板直接读正式的品类树（T-M1-01 的表，只读不写）：初始数据里的品名标识就是那里的。
 * 外径匹配容差不读参数中心，用 {@link #tolerance} 这个可以改的值。
 */
final class DimensionItDb implements AutoCloseable {

    static final SdpTestEnv ENV = SdpTestEnv.get();
    static final String BIZ_ACCOUNT = "sdp_biz";
    /** N 线测试用的标识段：9590000 至 9592999。 */
    static final long OPERATOR_ID = 9_590_001L;
    static final long ENTERPRISE_ID = 9_590_101L;
    static final LocalDateTime REVIEWED_AT = LocalDateTime.of(2026, 11, 30, 10, 15, 0);

    private static final String DIR = "deploy/migration/tidb/biz/";
    /** 迁移脚本，按版本。一个脚本里可以有几条建表语句。 */
    private static final List<String> SCRIPTS = List.of("V110__md_dim_def.sql", "V111__md_dim_band.sql",
            "V112__md_dim_std_value.sql", "V113__md_dim_std_alias.sql", "V114__md_dim_dn_map.sql",
            "V115__md_dim_merge_group.sql", "V116__md_dim_theory_weight.sql", "V117__md_dim_change_log.sql");
    private static final String SEED_SCRIPT = "V118__md_dim_seed.sql";
    /** 正式的表名。顺序有讲究：名字长的在前，替换表名时不会把长名字的前半截换掉。 */
    private static final List<String> TABLES = List.of("md_dim_band_scheme", "md_dim_band_member", "md_dim_band",
            "md_dim_def", "md_dim_rollup", "md_dim_std_value", "md_dim_std_alias", "md_dim_dn_map",
            "md_dim_merge_group", "md_dim_theory_weight", "md_dim_change_log");

    private final Map<String, String> itNames = new LinkedHashMap<>();
    final JdbcDimensionStore.Names names;
    final String log;

    final HikariDataSource adminSource;
    final HikariDataSource bizSource;
    /** 迁移账号：只用来建表、删表、灌大批数据。 */
    final JdbcTemplate admin;
    /** 业务后台服务的账号：被测的组件都用它。 */
    final JdbcTemplate biz;
    final TransactionTemplate bizTransaction;

    final JdbcDimensionStore store;
    final JdbcDimensionChangeLogStore changeLogs;
    final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    final List<Object> events = new CopyOnWriteArrayList<>();
    final IdGenerator ids;
    /** 外径匹配容差，毫米。测试里可以改。 */
    volatile BigDecimal tolerance = new BigDecimal("0.5");

    final DefaultCategoryDirectory categories;
    final DefaultDimensionDirectory directory;
    final DimensionAdminService admins;
    final DimensionChangeService changes;

    /**
     * @param tag 这一组临时表的名字里用的一段，每个测试类用自己的，互不相干
     */
    DimensionItDb(String tag) {
        ENV.requireUp();
        String prefix = "it_dim_" + tag + "_";
        for (String table : TABLES) {
            itNames.put(table, SdpTestEnv.requireItName(prefix + table.substring("md_dim_".length())));
        }
        names = new JdbcDimensionStore.Names(itName("md_dim_def"), itName("md_dim_rollup"),
                itName("md_dim_band_scheme"), itName("md_dim_band"), itName("md_dim_band_member"),
                itName("md_dim_std_value"), itName("md_dim_std_alias"), itName("md_dim_dn_map"),
                itName("md_dim_merge_group"), itName("md_dim_theory_weight"));
        log = itName("md_dim_change_log");

        adminSource = source(ENV.tidbAdminAccount(), 2);
        bizSource = source(BIZ_ACCOUNT, 8);
        admin = new JdbcTemplate(adminSource);
        biz = new JdbcTemplate(bizSource);
        bizTransaction = new TransactionTemplate(new DataSourceTransactionManager(bizSource));

        AtomicLong nextId = new AtomicLong(System.currentTimeMillis() * 1000);
        ids = nextId::incrementAndGet;
        ApplicationEventPublisher publisher = events::add;

        store = new JdbcDimensionStore(biz, names);
        changeLogs = new JdbcDimensionChangeLogStore(biz, log);
        categories = new DefaultCategoryDirectory(new JdbcCategoryStore(biz));
        directory = new DefaultDimensionDirectory(categories, store, () -> tolerance);
        admins = new DimensionAdminService(categories, directory, store, changeLogs, () -> tolerance);
        changes = new DimensionChangeService(categories, store, changeLogs, () -> tolerance, bizTransaction, ids,
                audit, publisher);
    }

    private static HikariDataSource source(String account, int poolSize) {
        HikariDataSource source = new HikariDataSource();
        source.setJdbcUrl(ENV.tidbUrl(SdpDatabase.BIZ));
        source.setUsername(account);
        source.setPassword(ENV.tidbPassword(account));
        source.setMaximumPoolSize(poolSize);
        source.setMinimumIdle(0);
        source.setPoolName("it-dim-" + account);
        // 和应用的连接一样按东八区（SdpDataSourceFactory）：运行环境的时区不是东八区时，时间写错了这里才看得出来
        source.addDataSourceProperty("connectionTimeZone", "Asia/Shanghai");
        source.addDataSourceProperty("forceConnectionTimeZoneToSession", "true");
        return source;
    }

    /** 建表并灌进迁移脚本里的初始数据。 */
    void create() {
        drop();
        int created = 0;
        for (String script : SCRIPTS) {
            for (String statement : statements(script)) {
                assertThat(statement).as(script + " 里只应该有建表语句").startsWith("CREATE TABLE md_dim_");
                admin.execute(renamed(statement));
                created++;
            }
        }
        assertThat(created).as("迁移脚本建的表数").isEqualTo(TABLES.size());
        for (String statement : statements(SEED_SCRIPT)) {
            assertThat(statement).as("初始数据脚本里只应该有插入语句").startsWith("INSERT INTO md_dim_");
            admin.execute(renamed(statement));
        }
    }

    /** 一个脚本里的各条语句，去掉了注释。 */
    static List<String> statements(String script) {
        String text = read(script).replaceAll("(?m)^\\s*--.*$", "");
        List<String> statements = new ArrayList<>();
        for (String statement : text.split(";\\s*(\\r?\\n|$)")) {
            if (!statement.isBlank()) {
                statements.add(statement.strip());
            }
        }
        return statements;
    }

    private String renamed(String statement) {
        String text = statement;
        for (Map.Entry<String, String> name : itNames.entrySet()) {
            text = text.replaceAll("\\b" + name.getKey() + "\\b", name.getValue());
        }
        return text;
    }

    void drop() {
        for (String table : itNames.values()) {
            admin.execute("DROP TABLE IF EXISTS " + table);
        }
    }

    String itName(String table) {
        String name = itNames.get(table);
        if (name == null) {
            throw new IllegalArgumentException(table);
        }
        return name;
    }

    List<String> itTables() {
        return List.copyOf(itNames.values());
    }

    private static String read(String script) {
        try {
            return Files.readString(ENV.repoRoot().resolve(DIR + script), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 以一个主数据管理员的身份操作（审计里的操作主体）。 */
    static void login() {
        RequestContext.setCurrentUser(new CurrentUser(OPERATOR_ID, null, PortalSide.PLATFORM, Set.of("op_master"),
                "it.dim." + OPERATOR_ID, "集成测试"));
    }

    static void logout() {
        RequestContext.clear();
    }

    /** 一张变更单的依据，带复核时间。 */
    static DimensionChangeContext context(String changeRef) {
        return new DimensionChangeContext(changeRef, OPERATOR_ID, "集成测试", "集成测试的变更原因", "影响评估：没有影响",
                REVIEWED_AT);
    }

    /** 记下来的领域事件。 */
    List<DimensionEvent> dimensionEvents() {
        return events.stream().filter(DimensionEvent.class::isInstance).map(DimensionEvent.class::cast).toList();
    }

    /** 审计里最后一行的事件。 */
    AuditEvent lastAudit() {
        return audit.rows().get(audit.rows().size() - 1).event();
    }

    int count(String table) {
        return admin.queryForObject("SELECT COUNT(*) FROM " + itName(table), Integer.class);
    }

    @Override
    public void close() {
        try {
            drop();
        } finally {
            bizSource.close();
            adminSource.close();
        }
    }
}
