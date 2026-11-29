package com.sdp.masterdata.region.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpDatabase;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.id.IdGenerator;
import com.sdp.masterdata.region.DefaultWarehouseDirectory;
import com.sdp.masterdata.region.RegionAdminService;
import com.sdp.masterdata.region.RegionSyncService;
import com.sdp.masterdata.region.RegionWarehouseEvent;
import com.sdp.masterdata.region.WarehouseAdminService;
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
 * 集成测试用的一套“地区与标准仓库”：照正式的迁移脚本（V40 至 V46）建 it_region_ 开头的临时表并灌进初始数据，
 * 被测的组件用业务后台服务的真实账号（sdp_biz）连库，全部指到临时表上，不动正式的表。
 * 临时表由迁移账号建和删。
 */
final class RegionItDb implements AutoCloseable {

    static final SdpTestEnv ENV = SdpTestEnv.get();
    static final String BIZ_ACCOUNT = "sdp_biz";

    private static final String DIR = "deploy/migration/tidb/biz/";
    /** 正式表名到迁移脚本。顺序有讲究：名字长的在前，替换表名时不会把长名字的前半截换掉。 */
    private static final Map<String, String> SCRIPTS = new LinkedHashMap<>();

    static {
        SCRIPTS.put("md_region_sync_item", "V42__md_region_sync_item.sql");
        SCRIPTS.put("md_region_change_log", "V45__md_region_change_log.sql");
        SCRIPTS.put("md_region_sync", "V41__md_region_sync.sql");
        SCRIPTS.put("md_warehouse_alias", "V44__md_warehouse_alias.sql");
        SCRIPTS.put("md_warehouse", "V43__md_warehouse.sql");
        SCRIPTS.put("md_region", "V40__md_region.sql");
    }

    private static final String SEED_SCRIPT = "V46__md_region_seed.sql";

    final String region;
    final String sync;
    final String item;
    final String warehouse;
    final String alias;
    final String log;

    final HikariDataSource adminSource;
    final HikariDataSource bizSource;
    /** 迁移账号：只用来建表、删表、灌大批数据。 */
    final JdbcTemplate admin;
    /** 业务后台服务的账号：被测的组件都用它。 */
    final JdbcTemplate biz;
    final TransactionTemplate bizTransaction;

    final JdbcRegionStore regions;
    final JdbcRegionSyncStore syncs;
    final JdbcWarehouseStore warehouses;
    final JdbcRegionChangeLogStore changeLogs;
    final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    final List<Object> events = new CopyOnWriteArrayList<>();
    final IdGenerator ids;

    final RegionAdminService regionAdmin;
    final RegionSyncService regionSync;
    final WarehouseAdminService warehouseAdmin;
    final DefaultWarehouseDirectory directory;

    /**
     * @param tag 这一组临时表的名字里用的一段，每个测试类用自己的，互不相干
     */
    RegionItDb(String tag) {
        ENV.requireUp();
        String prefix = "it_region_" + tag + "_";
        region = SdpTestEnv.requireItName(prefix + "region");
        sync = SdpTestEnv.requireItName(prefix + "sync");
        item = SdpTestEnv.requireItName(prefix + "sync_item");
        warehouse = SdpTestEnv.requireItName(prefix + "warehouse");
        alias = SdpTestEnv.requireItName(prefix + "wh_alias");
        log = SdpTestEnv.requireItName(prefix + "change_log");

        adminSource = source(ENV.tidbAdminAccount(), 2);
        bizSource = source(BIZ_ACCOUNT, 8);
        admin = new JdbcTemplate(adminSource);
        biz = new JdbcTemplate(bizSource);
        bizTransaction = new TransactionTemplate(new DataSourceTransactionManager(bizSource));

        AtomicLong nextId = new AtomicLong(System.currentTimeMillis() * 1000);
        ids = nextId::incrementAndGet;
        ApplicationEventPublisher publisher = events::add;

        regions = new JdbcRegionStore(biz, region);
        syncs = new JdbcRegionSyncStore(biz, sync, item);
        warehouses = new JdbcWarehouseStore(biz, warehouse, alias);
        changeLogs = new JdbcRegionChangeLogStore(biz, log);
        regionAdmin = new RegionAdminService(regions, syncs, warehouses, changeLogs);
        regionSync = new RegionSyncService(regions, syncs, warehouses, changeLogs, bizTransaction, ids, audit,
                publisher);
        warehouseAdmin = new WarehouseAdminService(warehouses, regions, changeLogs, bizTransaction, ids, audit,
                publisher);
        directory = new DefaultWarehouseDirectory(warehouses);
    }

    private static HikariDataSource source(String account, int poolSize) {
        HikariDataSource source = new HikariDataSource();
        source.setJdbcUrl(ENV.tidbUrl(SdpDatabase.BIZ));
        source.setUsername(account);
        source.setPassword(ENV.tidbPassword(account));
        source.setMaximumPoolSize(poolSize);
        source.setMinimumIdle(0);
        source.setPoolName("it-region-" + account);
        return source;
    }

    /** 建表并灌进迁移脚本里的初始数据（省级、地级）。 */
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
            assertThat(statement.strip()).as("初始数据脚本里只应该有插入语句").startsWith("INSERT INTO md_region");
            statements.add(statement.replaceAll("\\bmd_region_sync\\b", sync).replaceAll("\\bmd_region\\b", region));
        }
        return statements;
    }

    void drop() {
        for (String table : SCRIPTS.keySet()) {
            admin.execute("DROP TABLE IF EXISTS " + itName(table));
        }
    }

    String itName(String table) {
        return switch (table) {
            case "md_region" -> region;
            case "md_region_sync" -> sync;
            case "md_region_sync_item" -> item;
            case "md_warehouse" -> warehouse;
            case "md_warehouse_alias" -> alias;
            case "md_region_change_log" -> log;
            default -> throw new IllegalArgumentException(table);
        };
    }

    private static String read(String script) {
        try {
            return Files.readString(ENV.repoRoot().resolve(DIR + script), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 以一个主数据管理员的身份操作。 */
    static void loginAs(long userId, String name) {
        RequestContext.setCurrentUser(new CurrentUser(userId, null, PortalSide.PLATFORM, Set.of("op_master"),
                "it.region." + userId, name));
    }

    static void logout() {
        RequestContext.clear();
    }

    /** 记下来的领域事件里某一种的。 */
    <T extends RegionWarehouseEvent> List<T> events(Class<T> type) {
        return events.stream().filter(type::isInstance).map(type::cast).toList();
    }

    /** 审计里最后一行的事件。 */
    AuditEvent lastAudit() {
        return audit.rows().get(audit.rows().size() - 1).event();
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
