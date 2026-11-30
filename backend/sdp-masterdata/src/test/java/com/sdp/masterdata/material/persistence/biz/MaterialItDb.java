package com.sdp.masterdata.material.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpDatabase;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.id.IdGenerator;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.DimensionTemplate;
import com.sdp.masterdata.category.MeasureType;
import com.sdp.masterdata.material.DefaultMaterialDictionary;
import com.sdp.masterdata.material.MaterialChangeContext;
import com.sdp.masterdata.material.MaterialChangeService;
import com.sdp.masterdata.mill.DefaultBrandDictionary;
import com.sdp.masterdata.mill.InMemoryQualifiedCategoryLookup;
import com.sdp.masterdata.mill.MillAdminService;
import com.sdp.masterdata.mill.MillChangeService;
import com.sdp.masterdata.mill.persistence.biz.JdbcMillStore;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpTestEnv;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 集成测试用的一套“材质牌号、生产厂家与品牌”：照正式的迁移脚本（V120 至 V127）建 it_mat_ 开头的临时表，
 * 灌进迁移里的初始数据和测试环境的种子（原型里的生产厂家和品牌），被测的组件用业务后台服务的真实账号（sdp_biz）连库，
 * 全部指到临时表上，不动正式的表。临时表由迁移账号建和删。
 *
 * <p>品类树和厂家资格用替身：品类树是一份固定的大类清单（和 V78 的九个大类一样），资格大类是内存里的清单。
 */
public final class MaterialItDb implements AutoCloseable {

    public static final SdpTestEnv ENV = SdpTestEnv.get();
    public static final String BIZ_ACCOUNT = "sdp_biz";
    /** O 线测试用的标识段：9593000 至 9595999。操作人和企业标识都从这里取。 */
    public static final long OPERATOR_ID = 9_593_001L;

    private static final String MIGRATION_DIR = "deploy/migration/tidb/biz/";
    private static final String DEMO_SEED = "deploy/seed/tidb/30-mill-brand.sql";
    /** 正式表名到迁移脚本。 */
    private static final Map<String, String> SCRIPTS = new LinkedHashMap<>();

    static {
        SCRIPTS.put("md_material_change_log", "V126__md_material_change_log.sql");
        SCRIPTS.put("md_material_grade", "V120__md_material_grade.sql");
        SCRIPTS.put("md_material_alias", "V121__md_material_alias.sql");
        SCRIPTS.put("md_brand_category", "V124__md_brand_category.sql");
        SCRIPTS.put("md_brand_alias", "V125__md_brand_alias.sql");
        SCRIPTS.put("md_brand", "V123__md_brand.sql");
        SCRIPTS.put("md_mill", "V122__md_mill.sql");
    }

    private static final String SEED_SCRIPT = "V127__md_material_seed.sql";

    /** 品类树的替身里的大类：编码到名称，和 V78 的初始数据一样。 */
    public static final Map<String, String> CATEGORIES = new LinkedHashMap<>();

    static {
        CATEGORIES.put("CONSTRUCTION_STEEL", "建筑钢材");
        CATEGORIES.put("HOT_ROLLED_COIL", "热轧板卷");
        CATEGORIES.put("MEDIUM_PLATE", "中厚板");
        CATEGORIES.put("COLD_ROLLED_COATED", "冷轧及涂镀");
        CATEGORIES.put("PIPE", "管材");
        CATEGORIES.put("SECTION_STEEL", "型钢");
        CATEGORIES.put("SPECIAL_STEEL", "优特钢");
        CATEGORIES.put("STAINLESS_STEEL", "不锈钢");
        CATEGORIES.put("AUX_MATERIAL", "配套辅材");
    }

    private final Map<String, String> itNames = new LinkedHashMap<>();
    public final JdbcMaterialStore.Names materialNames;
    public final JdbcMillStore.Names millNames;

    final HikariDataSource adminSource;
    final HikariDataSource bizSource;
    /** 迁移账号：只用来建表、删表、灌大批数据。 */
    public final JdbcTemplate admin;
    /** 业务后台服务的账号：被测的组件都用它。 */
    public final JdbcTemplate biz;
    public final TransactionTemplate bizTransaction;

    public final JdbcMaterialStore materialStore;
    public final JdbcMillStore millStore;
    public final JdbcMaterialChangeLogStore changeLogs;
    public final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    public final List<Object> events = new CopyOnWriteArrayList<>();
    public final InMemoryQualifiedCategoryLookup qualifications = new InMemoryQualifiedCategoryLookup();
    public final IdGenerator ids;
    public final CategoryDirectory categories = new FixedCategories();

    public final DefaultMaterialDictionary materials;
    public final DefaultBrandDictionary brands;
    public final MaterialChangeService materialChanges;
    public final MillChangeService millChanges;
    public final MillAdminService millAdmins;

    /**
     * @param tag 这一组临时表的名字里用的一段，每个测试类用自己的，互不相干
     */
    public MaterialItDb(String tag) {
        ENV.requireUp();
        String prefix = "it_mat_" + tag + "_";
        for (String table : SCRIPTS.keySet()) {
            itNames.put(table, SdpTestEnv.requireItName(prefix + table.substring("md_".length())));
        }
        materialNames = new JdbcMaterialStore.Names(itName("md_material_grade"), itName("md_material_alias"));
        millNames = new JdbcMillStore.Names(itName("md_mill"), itName("md_brand"), itName("md_brand_category"),
                itName("md_brand_alias"));

        adminSource = source(ENV.tidbAdminAccount(), 2);
        bizSource = source(BIZ_ACCOUNT, 8);
        admin = new JdbcTemplate(adminSource);
        biz = new JdbcTemplate(bizSource);
        bizTransaction = new TransactionTemplate(new DataSourceTransactionManager(bizSource));

        AtomicLong nextId = new AtomicLong(System.currentTimeMillis() * 1000);
        ids = nextId::incrementAndGet;
        ApplicationEventPublisher publisher = events::add;

        materialStore = new JdbcMaterialStore(biz, materialNames);
        millStore = new JdbcMillStore(biz, millNames);
        changeLogs = new JdbcMaterialChangeLogStore(biz, itName("md_material_change_log"));
        materials = new DefaultMaterialDictionary(materialStore);
        brands = new DefaultBrandDictionary(millStore, qualifications);
        materialChanges = new MaterialChangeService(materialStore, changeLogs, bizTransaction, ids, audit, publisher);
        millChanges = new MillChangeService(millStore, changeLogs, categories, qualifications, bizTransaction, ids,
                audit, publisher);
        millAdmins = new MillAdminService(brands);
    }

    private static HikariDataSource source(String account, int poolSize) {
        HikariDataSource source = new HikariDataSource();
        source.setJdbcUrl(ENV.tidbUrl(SdpDatabase.BIZ));
        source.setUsername(account);
        source.setPassword(ENV.tidbPassword(account));
        source.setMaximumPoolSize(poolSize);
        source.setMinimumIdle(0);
        source.setPoolName("it-mat-" + account);
        return source;
    }

    /** 建表并灌进迁移脚本里的初始数据和测试环境的种子。 */
    public void create() {
        drop();
        for (Map.Entry<String, String> script : SCRIPTS.entrySet()) {
            String ddl = read(MIGRATION_DIR + script.getValue()).replaceAll("(?m)^\\s*--.*$", "").trim()
                    .replaceAll(";$", "");
            String head = "CREATE TABLE " + script.getKey() + " (";
            assertThat(ddl).as(script.getValue() + " 应当只有一条建表语句").contains(head).doesNotContain(";");
            admin.execute(ddl.replace(head, "CREATE TABLE " + itName(script.getKey()) + " ("));
        }
        for (String statement : seedStatements()) {
            admin.execute(statement);
        }
    }

    /** 迁移脚本里的初始数据加上测试环境的种子，表名换成临时表。 */
    public List<String> seedStatements() {
        List<String> statements = new ArrayList<>();
        for (String script : List.of(MIGRATION_DIR + SEED_SCRIPT, DEMO_SEED)) {
            String seed = read(script).replaceAll("(?m)^\\s*--.*$", "");
            for (String statement : seed.split(";\\s*(\\r?\\n|$)")) {
                if (statement.isBlank()) {
                    continue;
                }
                String text = statement.strip();
                assertThat(text).as("初始数据脚本里只应该有插入语句").matches("(?s)INSERT (IGNORE )?INTO md_.*");
                for (Map.Entry<String, String> name : itNames.entrySet()) {
                    text = text.replaceAll("\\b" + name.getKey() + "\\b", name.getValue());
                }
                statements.add(text);
            }
        }
        return statements;
    }

    /** 把七张表恢复成初始数据。 */
    public void restore(List<String> seed) {
        for (String table : itNames.values()) {
            admin.update("DELETE FROM " + table);
        }
        seed.forEach(admin::execute);
        audit.clear();
        events.clear();
        qualifications.clear();
    }

    public void drop() {
        for (String table : itNames.values()) {
            admin.execute("DROP TABLE IF EXISTS " + table);
        }
    }

    public String itName(String table) {
        String name = itNames.get(table);
        if (name == null) {
            throw new IllegalArgumentException(table);
        }
        return name;
    }

    private static String read(String script) {
        try {
            return Files.readString(ENV.repoRoot().resolve(script), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 以一个主数据管理员的身份操作（审计里的操作主体）。 */
    public static void login() {
        RequestContext.setCurrentUser(new CurrentUser(OPERATOR_ID, null, PortalSide.PLATFORM, Set.of("op_master"),
                "it.mat." + OPERATOR_ID, "集成测试"));
    }

    public static void logout() {
        RequestContext.clear();
    }

    /** 一张变更单的依据。 */
    public static MaterialChangeContext context(String changeRef) {
        return new MaterialChangeContext(changeRef, OPERATOR_ID, "集成测试", "集成测试的变更原因", "影响评估：没有影响");
    }

    /** 记下来的领域事件里某一种的。 */
    public <T> List<T> events(Class<T> type) {
        return events.stream().filter(type::isInstance).map(type::cast).toList();
    }

    /** 审计里最后一行的事件。 */
    public AuditEvent lastAudit() {
        return audit.rows().get(audit.rows().size() - 1).event();
    }

    public int count(String table) {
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

    /** 品类树的替身：只回答“这些大类编码存在不存在”，别的问题这里用不到。 */
    private static final class FixedCategories implements CategoryDirectory {

        @Override
        public Map<String, CategoryFacts> lookup(Collection<String> categoryCodes) {
            Map<String, CategoryFacts> found = new LinkedHashMap<>();
            long id = 7001;
            for (Map.Entry<String, String> category : CATEGORIES.entrySet()) {
                if (categoryCodes.contains(category.getKey())) {
                    boolean steel = !category.getKey().equals("AUX_MATERIAL");
                    found.put(category.getKey(), new CategoryFacts(id, category.getKey(), category.getValue(), true,
                            true, steel, steel ? MeasureType.TONNAGE : MeasureType.QUANTITY));
                }
                id++;
            }
            return found;
        }

        @Override
        public List<CategoryFacts> categories() {
            throw new UnsupportedOperationException();
        }

        @Override
        public CategoryTree tree() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ProductInfo> product(long productId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<DimensionTemplate> templates() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<UnitMatch> matchUnit(long productId, String uploadUnit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<CompatCheck> checkCompat(long productId, String materialCode) {
            throw new UnsupportedOperationException();
        }
    }
}
