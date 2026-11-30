package com.sdp.masterdata.category.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpDatabase;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.id.IdGenerator;
import com.sdp.masterdata.category.CategoryAdminService;
import com.sdp.masterdata.category.CategoryChangeService;
import com.sdp.masterdata.category.CategoryEvent;
import com.sdp.masterdata.category.ChangeContext;
import com.sdp.masterdata.category.DefaultCategoryDirectory;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpTestEnv;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
 * 集成测试用的一套“品类树”：照正式的迁移脚本（V70 至 V78）建 it_cat_ 开头的临时表并灌进初始数据，
 * 被测的组件用业务后台服务的真实账号（sdp_biz）连库，全部指到临时表上，不动正式的表。
 * 临时表由迁移账号建和删。
 */
final class CategoryItDb implements AutoCloseable {

    static final SdpTestEnv ENV = SdpTestEnv.get();
    static final String BIZ_ACCOUNT = "sdp_biz";
    /** J 线测试用的操作人标识段：9540000 至 9549999。 */
    static final long OPERATOR_ID = 9_540_001L;

    private static final String DIR = "deploy/migration/tidb/biz/";
    /** 正式表名到迁移脚本。顺序有讲究：名字长的在前，替换表名时不会把长名字的前半截换掉。 */
    private static final Map<String, String> SCRIPTS = new LinkedHashMap<>();

    static {
        SCRIPTS.put("md_dimension_template_dim", "V72__md_dimension_template_dim.sql");
        SCRIPTS.put("md_dimension_template", "V71__md_dimension_template.sql");
        SCRIPTS.put("md_product_unit_conv", "V75__md_product_unit_conv.sql");
        SCRIPTS.put("md_product_config", "V74__md_product_config.sql");
        SCRIPTS.put("md_product_compat", "V76__md_product_compat.sql");
        SCRIPTS.put("md_product", "V73__md_product.sql");
        SCRIPTS.put("md_category_change_log", "V77__md_category_change_log.sql");
        SCRIPTS.put("md_category", "V70__md_category.sql");
    }

    private static final String SEED_SCRIPT = "V78__md_category_seed.sql";

    private final Map<String, String> itNames = new LinkedHashMap<>();
    final JdbcCategoryStore.Names names;
    final String log;

    final HikariDataSource adminSource;
    final HikariDataSource bizSource;
    /** 迁移账号：只用来建表、删表、灌大批数据。 */
    final JdbcTemplate admin;
    /** 业务后台服务的账号：被测的组件都用它。 */
    final JdbcTemplate biz;
    final TransactionTemplate bizTransaction;

    final JdbcCategoryStore store;
    final JdbcCategoryChangeLogStore changeLogs;
    final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    final List<Object> events = new CopyOnWriteArrayList<>();
    /** 材质字典的替身：放进这里的牌号算“不存在”。 */
    final Set<String> unknownMaterials = java.util.concurrent.ConcurrentHashMap.newKeySet();
    final IdGenerator ids;

    final DefaultCategoryDirectory directory;
    final CategoryAdminService admins;
    final CategoryChangeService changes;

    /**
     * @param tag 这一组临时表的名字里用的一段，每个测试类用自己的，互不相干
     */
    CategoryItDb(String tag) {
        ENV.requireUp();
        String prefix = "it_cat_" + tag + "_";
        for (String table : SCRIPTS.keySet()) {
            itNames.put(table, SdpTestEnv.requireItName(prefix + table.substring("md_".length())));
        }
        names = new JdbcCategoryStore.Names(itName("md_category"), itName("md_product"), itName("md_product_config"),
                itName("md_product_unit_conv"), itName("md_product_compat"), itName("md_dimension_template"),
                itName("md_dimension_template_dim"));
        log = itName("md_category_change_log");

        adminSource = source(ENV.tidbAdminAccount(), 2);
        bizSource = source(BIZ_ACCOUNT, 8);
        admin = new JdbcTemplate(adminSource);
        biz = new JdbcTemplate(bizSource);
        bizTransaction = new TransactionTemplate(new DataSourceTransactionManager(bizSource));

        AtomicLong nextId = new AtomicLong(System.currentTimeMillis() * 1000);
        ids = nextId::incrementAndGet;
        ApplicationEventPublisher publisher = events::add;

        store = new JdbcCategoryStore(biz, names);
        changeLogs = new JdbcCategoryChangeLogStore(biz, log);
        directory = new DefaultCategoryDirectory(store);
        admins = new CategoryAdminService(directory, store, changeLogs);
        changes = new CategoryChangeService(store, changeLogs, codes -> {
            Set<String> unknown = new java.util.TreeSet<>(codes);
            unknown.retainAll(unknownMaterials);
            return unknown;
        }, bizTransaction, ids, audit, publisher);
    }

    private static HikariDataSource source(String account, int poolSize) {
        HikariDataSource source = new HikariDataSource();
        source.setJdbcUrl(ENV.tidbUrl(SdpDatabase.BIZ));
        source.setUsername(account);
        source.setPassword(ENV.tidbPassword(account));
        source.setMaximumPoolSize(poolSize);
        source.setMinimumIdle(0);
        source.setPoolName("it-cat-" + account);
        return source;
    }

    /** 建表并灌进迁移脚本里的初始数据。 */
    void create() {
        drop();
        for (Map.Entry<String, String> script : SCRIPTS.entrySet()) {
            String ddl = read(script.getValue()).replaceAll("(?m)^\\s*--.*$", "").trim().replaceAll(";$", "");
            String head = "CREATE TABLE " + script.getKey() + " (";
            assertThat(ddl).as(script.getValue() + " 应当只有一条建表语句").contains(head).doesNotContain(";");
            admin.execute(ddl.replace(head, "CREATE TABLE " + itName(script.getKey()) + " ("));
        }
        for (String statement : seedStatements()) {
            admin.execute(statement);
        }
    }

    /** 迁移脚本里的初始数据，表名换成临时表。 */
    List<String> seedStatements() {
        String seed = read(SEED_SCRIPT).replaceAll("(?m)^\\s*--.*$", "");
        List<String> statements = new ArrayList<>();
        for (String statement : seed.split(";\\s*(\\r?\\n|$)")) {
            if (statement.isBlank()) {
                continue;
            }
            String text = statement.strip();
            assertThat(text).as("初始数据脚本里只应该有插入语句").startsWith("INSERT INTO md_");
            for (Map.Entry<String, String> name : itNames.entrySet()) {
                text = text.replaceAll("\\b" + name.getKey() + "\\b", name.getValue());
            }
            statements.add(text);
        }
        return statements;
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
                "it.cat." + OPERATOR_ID, "集成测试"));
    }

    static void logout() {
        RequestContext.clear();
    }

    /** 一张变更单的依据。 */
    static ChangeContext context(String changeRef) {
        return new ChangeContext(changeRef, OPERATOR_ID, "集成测试", "集成测试的变更原因", "影响评估：没有影响");
    }

    /** 记下来的领域事件里某一种的。 */
    <T extends CategoryEvent> List<T> events(Class<T> type) {
        return events.stream().filter(type::isInstance).map(type::cast).toList();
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
