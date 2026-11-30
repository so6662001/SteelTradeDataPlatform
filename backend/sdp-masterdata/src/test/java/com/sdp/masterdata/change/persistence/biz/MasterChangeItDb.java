package com.sdp.masterdata.change.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpDatabase;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.params.EffectiveParam;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import com.sdp.masterdata.category.DefaultCategoryDirectory;
import com.sdp.masterdata.category.persistence.biz.JdbcCategoryStore;
import com.sdp.masterdata.change.ChangeActor;
import com.sdp.masterdata.change.ChangeClock;
import com.sdp.masterdata.change.ChangeJson;
import com.sdp.masterdata.change.ChangeOp;
import com.sdp.masterdata.change.ChangeOpExecutor;
import com.sdp.masterdata.change.ChangeOpKind;
import com.sdp.masterdata.change.DictVersionService;
import com.sdp.masterdata.change.HistoryRules;
import com.sdp.masterdata.change.HistoryTreatment;
import com.sdp.masterdata.change.InMemoryMasterChangeAudience;
import com.sdp.masterdata.change.MasterChangeActivator;
import com.sdp.masterdata.change.MasterChangeNotifier;
import com.sdp.masterdata.change.MasterChangeService;
import com.sdp.masterdata.change.ModuleChangeOpExecutor;
import com.sdp.masterdata.change.NormBackfillService;
import com.sdp.masterdata.change.OpContext;
import com.sdp.masterdata.change.OpResult;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry.HistoryHandling;
import com.sdp.masterdata.dimension.DimensionErrorCode;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpTestEnv;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 集成测试用的一套主数据变更流程：照正式的迁移脚本（V160 至 V165）建 it_mdc_ 开头的临时表，灌进 V163 的初始版本号。
 * 被测的组件用业务后台服务的真实账号（sdp_biz）连库，五张表全部指到临时表上，不动正式的表。临时表由迁移账号建和删。
 *
 * <p>四个模块的改动入口有两种用法。默认换成替身 {@link FakeExecutor}：流程自己的规则在这里测，品类树直接读正式的表
 * （T-M1-01 的，只读不写）。要看每一种操作真的落到四个模块上时，用带 {@code realModules} 的构造方法：四个模块的表也照迁移脚本
 * 建成临时表（{@link ModuleTablesItDb}），执行器是正式的 {@link ModuleChangeOpExecutor}，品类树读的也是临时表。
 * 参数、受众、通知、审计都是放在内存里的；时间用可以拨的钟。
 */
final class MasterChangeItDb implements AutoCloseable {

    static final SdpTestEnv ENV = SdpTestEnv.get();
    static final String BIZ_ACCOUNT = "sdp_biz";
    /** T 线测试用的标识段：9605000 至 9609999。 */
    static final ChangeActor DRAFTER = new ChangeActor(9_605_001L, "起草人甲");
    static final ChangeActor REVIEWER = new ChangeActor(9_605_002L, "复核人乙");
    static final ChangeActor OTHER = new ChangeActor(9_605_003L, "旁人丙");

    private static final String DIR = "deploy/migration/tidb/biz/";
    private static final List<String> SCRIPTS = List.of("V160__master_change.sql", "V161__md_dict_version.sql",
            "V162__md_dict_version_log.sql", "V164__norm_backfill_batch.sql", "V165__norm_backfill_item.sql");
    private static final String SEED_SCRIPT = "V163__md_dict_version_seed.sql";
    /** 正式的表名。名字长的在前：替换表名时不会把长名字的前半截换掉。 */
    private static final List<String> TABLES = List.of("md_dict_version_log", "md_dict_version", "master_change",
            "norm_backfill_batch", "norm_backfill_item");

    private final Map<String, String> itNames = new LinkedHashMap<>();
    final HikariDataSource adminSource;
    final HikariDataSource bizSource;
    /** 迁移账号：只用来建表、删表、灌大批数据。 */
    final JdbcTemplate admin;
    /** 业务后台服务的账号：被测的组件都用它。 */
    final JdbcTemplate biz;
    final TransactionTemplate bizTransaction;

    final AtomicReference<Instant> instant = new AtomicReference<>(Instant.parse("2026-11-20T02:00:00Z"));
    final ChangeClock clock = new ChangeClock(new Clock() {
        @Override
        public ZoneId getZone() {
            return ChangeClock.ZONE;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant.get();
        }
    });
    final Map<String, EffectiveParam> paramValues = new LinkedHashMap<>();
    final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    final InMemoryNotificationPublisher notifications = new InMemoryNotificationPublisher();
    final InMemoryMasterChangeAudience audience = new InMemoryMasterChangeAudience();
    final FakeExecutor executor = new FakeExecutor();
    /** 四个模块的临时表；用替身执行器时为 null。 */
    final ModuleTablesItDb modules;
    /** 四个模块在变更生效以后发出来的领域事件（用正式的执行器时才有）。 */
    final List<Object> events = new CopyOnWriteArrayList<>();
    final IdGenerator ids;

    final ChangeJson json = new ChangeJson();
    final JdbcMasterChangeStore store;
    final JdbcDictVersionStore dictStore;
    final JdbcNormBackfillStore backfillStore;
    final DefaultCategoryDirectory categories;
    final DictVersionService dictVersions;
    final NormBackfillService backfill;
    final MasterChangeNotifier notifier;
    final MasterChangeService service;
    final MasterChangeActivator activator;

    /**
     * @param tag 这一组临时表的名字里用的一段，每个测试类用自己的，互不相干
     */
    MasterChangeItDb(String tag) {
        this(tag, false);
    }

    /**
     * @param tag         这一组临时表的名字里用的一段，每个测试类用自己的，互不相干
     * @param realModules 是不是连四个模块的表也建成临时表、用正式的执行器
     */
    MasterChangeItDb(String tag, boolean realModules) {
        ENV.requireUp();
        for (String table : TABLES) {
            itNames.put(table, SdpTestEnv.requireItName("it_mdc_" + tag + "_" + table));
        }
        adminSource = source(ENV.tidbAdminAccount(), 2);
        bizSource = source(BIZ_ACCOUNT, 8);
        admin = new JdbcTemplate(adminSource);
        biz = new JdbcTemplate(bizSource);
        bizTransaction = new TransactionTemplate(new DataSourceTransactionManager(bizSource));
        AtomicLong nextId = new AtomicLong(System.currentTimeMillis() * 1000);
        ids = nextId::incrementAndGet;
        param(PlatformParams.DISCLOSURE_BACKFILL_FREQUENCY, "MONTHLY");
        param(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH, "10");
        param(PlatformParams.DISCLOSURE_K, "5");
        param(PlatformParams.OTHER_CATEGORY_CHANGE_NOTICE_DAYS, "30");
        ParamReader params = new ParamReader() {
            @Override
            public ParamSnapshot snapshot() {
                return new ParamSnapshot(Map.copyOf(paramValues), Map.of(), LocalDateTime.of(2026, 11, 20, 10, 0));
            }

            @Override
            public ParamSnapshot fresh() {
                return snapshot();
            }
        };

        store = new JdbcMasterChangeStore(biz, itName("master_change"));
        dictStore = new JdbcDictVersionStore(biz, itName("md_dict_version"), itName("md_dict_version_log"));
        backfillStore = new JdbcNormBackfillStore(biz, itName("norm_backfill_batch"), itName("norm_backfill_item"));
        modules = realModules ? new ModuleTablesItDb(tag, admin, biz, bizTransaction, ids) : null;
        categories = realModules ? modules.categories : new DefaultCategoryDirectory(new JdbcCategoryStore(biz));
        ChangeOpExecutor opExecutor = realModules ? new ModuleChangeOpExecutor(modules.factory(), audit, events::add,
                modules.categories, modules.dimensionLogs, json) : executor;
        dictVersions = new DictVersionService(dictStore);
        backfill = new NormBackfillService(backfillStore, () -> params, ids, clock);
        notifier = new MasterChangeNotifier(store, json, () -> notifications, audience, categories, clock);
        service = new MasterChangeService(store, json, opExecutor, categories, audience, () -> params, backfill,
                notifier, bizTransaction, ids, audit, clock);
        activator = new MasterChangeActivator(store, json, opExecutor, backfill, dictVersions, notifier,
                bizTransaction, audit, clock);
    }

    /**
     * 四个改动入口的替身。只记下被叫到了什么、照规则给出每个操作的结果；可以让某一种操作不合规则。
     * 统计维度的操作里，新增规格、登记别名、对照表新增写法算在回补范围内，别的算“可以申请重算”。
     */
    static final class FakeExecutor implements ChangeOpExecutor {

        /** 一次调用。 */
        record Call(boolean trial, List<ChangeOp> ops, OpContext context, boolean inTransaction) {
        }

        final List<Call> calls = new CopyOnWriteArrayList<>();
        /** 试做时这一种操作不合规则。 */
        volatile ChangeOpKind rejectInTrial;
        /** 正式做时这一种操作不合规则。 */
        volatile ChangeOpKind rejectLive;

        @Override
        public List<OpResult> execute(List<ChangeOp> ops, OpContext context, boolean trial) {
            calls.add(new Call(trial, ops, context, TransactionSynchronizationManager.isActualTransactionActive()));
            List<OpResult> results = new ArrayList<>();
            for (int i = 0; i < ops.size(); i++) {
                ChangeOp op = ops.get(i);
                if (op.kind() == (trial ? rejectInTrial : rejectLive)) {
                    throw new BizException(DimensionErrorCode.STATE_CHANGED,
                            "第 " + (i + 1) + " 个操作（" + op.kind().label() + "）：数据已经被别的变更改过");
                }
                HistoryHandling handling = !op.kind().dimension() ? null
                        : Set.of(ChangeOpKind.STD_VALUE_ADD, ChangeOpKind.ALIAS_ADD, ChangeOpKind.DN_ENTRY_ADD)
                                .contains(op.kind()) ? HistoryHandling.BACKFILL : HistoryHandling.RECALC;
                HistoryTreatment history = HistoryRules.treatmentOf(op, handling);
                OpResult.Backfill facts = history.inBackfillScope() ? new OpResult.Backfill(logIdOf(i),
                        op.kind() == ChangeOpKind.ALIAS_ADD ? "ALIAS_ADD" : "SPEC_ADD", 700501L, "焊管",
                        "写法 " + op.textOf("aliasText") + " 归到规格", "DN15") : null;
                results.add(new OpResult(i, op.kind(), op.kind().label(), Map.of("值", "旧"), Map.of("值", "新"),
                        history, facts));
            }
            return results;
        }

        static long logIdOf(int index) {
            return 9_605_000_000_000L + index;
        }

        List<Call> live() {
            return calls.stream().filter(call -> !call.trial()).toList();
        }
    }

    void param(ParamDefinition definition, String value) {
        paramValues.put(definition.code(), new EffectiveParam(definition, value, 1, null, false));
    }

    /** 把钟拨到这一天的上午十点（东八区）。 */
    void today(LocalDate day) {
        instant.set(day.atTime(10, 0).atZone(ChangeClock.ZONE).toInstant());
    }

    private static HikariDataSource source(String account, int poolSize) {
        HikariDataSource source = new HikariDataSource();
        source.setJdbcUrl(ENV.tidbUrl(SdpDatabase.BIZ));
        source.setUsername(account);
        source.setPassword(ENV.tidbPassword(account));
        source.setMaximumPoolSize(poolSize);
        source.setMinimumIdle(0);
        source.setPoolName("it-mdc-" + account);
        // 和应用的连接一样按东八区（SdpDataSourceFactory）：运行环境的时区不是东八区时，时间写错了这里才看得出来
        source.addDataSourceProperty("connectionTimeZone", "Asia/Shanghai");
        source.addDataSourceProperty("forceConnectionTimeZoneToSession", "true");
        return source;
    }

    /** 建表并灌进迁移脚本里的初始版本号。 */
    void create() {
        drop();
        int created = 0;
        for (String script : SCRIPTS) {
            for (String statement : statements(script)) {
                assertThat(statement).as(script + " 里只应该有建表语句").startsWith("CREATE TABLE ");
                admin.execute(renamed(statement));
                created++;
            }
        }
        assertThat(created).as("迁移脚本建的表数").isEqualTo(TABLES.size());
        for (String statement : statements(SEED_SCRIPT)) {
            assertThat(statement).as("初始数据脚本里只应该有插入语句").startsWith("INSERT INTO md_dict_version");
            admin.execute(renamed(statement));
        }
        if (modules != null) {
            modules.create();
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
        if (modules != null) {
            modules.drop();
        }
    }

    /** 清空五张表的数据，版本号回到初始的；四个模块的临时表恢复成初始数据。 */
    void reset() {
        for (String table : List.of("master_change", "norm_backfill_batch", "norm_backfill_item",
                "md_dict_version_log", "md_dict_version")) {
            admin.execute("TRUNCATE TABLE " + itName(table));
        }
        for (String statement : statements(SEED_SCRIPT)) {
            admin.execute(renamed(statement));
        }
        audit.clear();
        notifications.clear();
        audience.clear();
        executor.calls.clear();
        executor.rejectInTrial = null;
        executor.rejectLive = null;
        events.clear();
        if (modules != null) {
            modules.restore();
        }
    }

    String itName(String table) {
        String name = itNames.get(table);
        if (name == null) {
            throw new IllegalArgumentException(table);
        }
        return name;
    }

    private static String read(String script) {
        try {
            return Files.readString(ENV.repoRoot().resolve(DIR + script), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 以一个主数据管理员的身份操作（审计里的操作主体）。 */
    static void login(ChangeActor actor) {
        RequestContext.setCurrentUser(new CurrentUser(actor.userId(), null, PortalSide.PLATFORM, Set.of("op_master"),
                "it.mdc." + actor.userId(), actor.name()));
    }

    static void logout() {
        RequestContext.clear();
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
