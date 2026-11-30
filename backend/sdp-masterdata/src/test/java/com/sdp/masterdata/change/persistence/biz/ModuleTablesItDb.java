package com.sdp.masterdata.change.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.id.IdGenerator;
import com.sdp.masterdata.category.CategoryChangeService;
import com.sdp.masterdata.category.DefaultCategoryDirectory;
import com.sdp.masterdata.category.persistence.biz.JdbcCategoryChangeLogStore;
import com.sdp.masterdata.category.persistence.biz.JdbcCategoryStore;
import com.sdp.masterdata.change.ModuleChangeOpExecutor;
import com.sdp.masterdata.change.ModuleChangeOpExecutor.Services;
import com.sdp.masterdata.dimension.DimensionChangeService;
import com.sdp.masterdata.dimension.persistence.biz.JdbcDimensionChangeLogStore;
import com.sdp.masterdata.dimension.persistence.biz.JdbcDimensionStore;
import com.sdp.masterdata.material.DefaultMaterialDictionary;
import com.sdp.masterdata.material.MaterialChangeService;
import com.sdp.masterdata.material.persistence.biz.JdbcMaterialChangeLogStore;
import com.sdp.masterdata.material.persistence.biz.JdbcMaterialStore;
import com.sdp.masterdata.mill.InMemoryQualifiedCategoryLookup;
import com.sdp.masterdata.mill.MillChangeService;
import com.sdp.masterdata.mill.persistence.biz.JdbcMillStore;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 四个模块（品类树、统计维度、材质、生产厂家与品牌）的表在集成测试里的一份：照正式的迁移脚本建 it_mdc_ 开头的临时表，
 * 灌进迁移里的初始数据和测试环境的种子（原型里的生产厂家和品牌）。四个模块真的改动入口全部指到这些临时表上，
 * 所以变更单的每一种操作都可以在真的数据库上真的生效，而不动正式的表。
 *
 * <p>连库、事务都用 {@link MasterChangeItDb} 的那一套（业务后台服务的账号、同一个数据源）：
 * 试做的回滚、整单一个事务生效要管得住四个模块写的东西，就得是同一个事务管理器。
 */
final class ModuleTablesItDb {

    private static final String MIGRATION_DIR = "deploy/migration/tidb/biz/";
    private static final List<String> SCRIPTS = List.of("V70__md_category.sql", "V71__md_dimension_template.sql",
            "V72__md_dimension_template_dim.sql", "V73__md_product.sql", "V74__md_product_config.sql",
            "V75__md_product_unit_conv.sql", "V76__md_product_compat.sql", "V77__md_category_change_log.sql",
            "V110__md_dim_def.sql", "V111__md_dim_band.sql", "V112__md_dim_std_value.sql",
            "V113__md_dim_std_alias.sql", "V114__md_dim_dn_map.sql", "V115__md_dim_merge_group.sql",
            "V116__md_dim_theory_weight.sql", "V117__md_dim_change_log.sql", "V120__md_material_grade.sql",
            "V121__md_material_alias.sql", "V122__md_mill.sql", "V123__md_brand.sql", "V124__md_brand_category.sql",
            "V125__md_brand_alias.sql", "V126__md_material_change_log.sql");
    private static final List<String> SEEDS = List.of(MIGRATION_DIR + "V78__md_category_seed.sql",
            MIGRATION_DIR + "V118__md_dim_seed.sql", MIGRATION_DIR + "V127__md_material_seed.sql",
            "deploy/seed/tidb/30-mill-brand.sql");
    /** 正式的表名，二十六张。 */
    static final List<String> TABLES = List.of("md_category", "md_dimension_template", "md_dimension_template_dim",
            "md_product", "md_product_config", "md_product_unit_conv", "md_product_compat", "md_category_change_log",
            "md_dim_def", "md_dim_rollup", "md_dim_band_scheme", "md_dim_band", "md_dim_band_member",
            "md_dim_std_value", "md_dim_std_alias", "md_dim_dn_map", "md_dim_merge_group", "md_dim_theory_weight",
            "md_dim_change_log", "md_material_grade", "md_material_alias", "md_mill", "md_brand",
            "md_brand_category", "md_brand_alias", "md_material_change_log");

    private final Map<String, String> itNames = new LinkedHashMap<>();
    private final JdbcTemplate admin;
    private final JdbcTemplate biz;
    private final TransactionTemplate bizTransaction;
    private final IdGenerator ids;
    private List<String> seed = List.of();

    final JdbcCategoryStore categoryStore;
    final JdbcCategoryChangeLogStore categoryLogs;
    final JdbcDimensionStore dimensionStore;
    final JdbcDimensionChangeLogStore dimensionLogs;
    final JdbcMaterialStore materialStore;
    final JdbcMillStore millStore;
    final JdbcMaterialChangeLogStore materialLogs;
    final DefaultCategoryDirectory categories;
    final DefaultMaterialDictionary materials;
    /** 厂家资格的替身：哪家企业有哪些大类的有效资格。 */
    final InMemoryQualifiedCategoryLookup qualifications = new InMemoryQualifiedCategoryLookup();
    /** 外径匹配容差，毫米。 */
    final BigDecimal tolerance = new BigDecimal("0.5");
    /** 测试自己准备数据用的一套改动入口：留痕和事件都不要。 */
    final Services fixtures;

    /**
     * @param tag 这一组临时表的名字里用的一段
     */
    ModuleTablesItDb(String tag, JdbcTemplate admin, JdbcTemplate biz, TransactionTemplate bizTransaction,
            IdGenerator ids) {
        this.admin = admin;
        this.biz = biz;
        this.bizTransaction = bizTransaction;
        this.ids = ids;
        for (String table : TABLES) {
            itNames.put(table, SdpTestEnv.requireItName("it_mdc_" + tag + "_" + table.substring("md_".length())));
        }
        categoryStore = new JdbcCategoryStore(biz, new JdbcCategoryStore.Names(itName("md_category"),
                itName("md_product"), itName("md_product_config"), itName("md_product_unit_conv"),
                itName("md_product_compat"), itName("md_dimension_template"), itName("md_dimension_template_dim")));
        categoryLogs = new JdbcCategoryChangeLogStore(biz, itName("md_category_change_log"));
        dimensionStore = new JdbcDimensionStore(biz, new JdbcDimensionStore.Names(itName("md_dim_def"),
                itName("md_dim_rollup"), itName("md_dim_band_scheme"), itName("md_dim_band"),
                itName("md_dim_band_member"), itName("md_dim_std_value"), itName("md_dim_std_alias"),
                itName("md_dim_dn_map"), itName("md_dim_merge_group"), itName("md_dim_theory_weight")));
        dimensionLogs = new JdbcDimensionChangeLogStore(biz, itName("md_dim_change_log"));
        materialStore = new JdbcMaterialStore(biz,
                new JdbcMaterialStore.Names(itName("md_material_grade"), itName("md_material_alias")));
        millStore = new JdbcMillStore(biz, new JdbcMillStore.Names(itName("md_mill"), itName("md_brand"),
                itName("md_brand_category"), itName("md_brand_alias")));
        materialLogs = new JdbcMaterialChangeLogStore(biz, itName("md_material_change_log"));
        categories = new DefaultCategoryDirectory(categoryStore);
        materials = new DefaultMaterialDictionary(materialStore);
        fixtures = services(new InMemoryAuditLogger(), event -> {
        });
    }

    /** 建一套四个模块的改动入口，和业务后台里装配的一样（MasterChangeAdminConfiguration），只是表是临时表。 */
    Services services(AuditLogger audit, ApplicationEventPublisher events) {
        return new Services(
                new CategoryChangeService(categoryStore, categoryLogs, materials, bizTransaction, ids, audit, events),
                new DimensionChangeService(categories, dimensionStore, dimensionLogs, () -> tolerance,
                        bizTransaction, ids, audit, events),
                new MaterialChangeService(materialStore, materialLogs, bizTransaction, ids, audit, events),
                new MillChangeService(millStore, materialLogs, categories, qualifications, bizTransaction, ids,
                        audit, events));
    }

    ModuleChangeOpExecutor.ServiceFactory factory() {
        return this::services;
    }

    /** 建表并灌进初始数据。 */
    void create() {
        drop();
        int created = 0;
        for (String script : SCRIPTS) {
            for (String statement : statements(MIGRATION_DIR + script)) {
                assertThat(statement).as(script + " 里只应该有建表语句").startsWith("CREATE TABLE md_");
                admin.execute(renamed(statement));
                created++;
            }
        }
        assertThat(created).as("迁移脚本建的表数").isEqualTo(TABLES.size());
        List<String> inserts = new ArrayList<>();
        for (String script : SEEDS) {
            for (String statement : statements(script)) {
                assertThat(statement).as(script + " 里只应该有插入语句").matches("(?s)INSERT (IGNORE )?INTO md_.*");
                inserts.add(renamed(statement));
            }
        }
        seed = List.copyOf(inserts);
        seed.forEach(admin::execute);
    }

    /** 把二十六张表恢复成初始数据。 */
    void restore() {
        for (String table : itNames.values()) {
            admin.update("DELETE FROM " + table);
        }
        seed.forEach(admin::execute);
        qualifications.clear();
    }

    void drop() {
        for (String table : itNames.values()) {
            admin.execute("DROP TABLE IF EXISTS " + table);
        }
    }

    /**
     * 二十六张表现在的样子：表名（正式的名字）到各行的文字，行按文字排了序。两次的结果相等，就是一行都没有变。
     */
    Map<String, List<String>> snapshot() {
        Map<String, List<String>> tables = new TreeMap<>();
        for (Map.Entry<String, String> name : itNames.entrySet()) {
            List<String> rows = new ArrayList<>();
            for (Map<String, Object> row : biz.queryForList("SELECT * FROM " + name.getValue())) {
                rows.add(row.toString());
            }
            rows.sort(null);
            tables.put(name.getKey(), List.copyOf(rows));
        }
        return tables;
    }

    String itName(String table) {
        String name = itNames.get(table);
        if (name == null) {
            throw new IllegalArgumentException(table);
        }
        return name;
    }

    private static List<String> statements(String script) {
        String text;
        try {
            text = Files.readString(MasterChangeItDb.ENV.repoRoot().resolve(script), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<String> statements = new ArrayList<>();
        for (String statement : text.replaceAll("(?m)^\\s*--.*$", "").split(";\\s*(\\r?\\n|$)")) {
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
}
