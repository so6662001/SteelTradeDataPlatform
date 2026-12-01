package com.sdp.masterdata.dict.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpDatabase;
import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.change.DictVersionService;
import com.sdp.masterdata.change.persistence.biz.JdbcDictVersionStore;
import com.sdp.masterdata.dict.DictAssembler;
import com.sdp.testsupport.env.SdpTestEnv;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 字典读的那些表在集成测试里的一份：照正式的迁移脚本建 it_dic_ 开头的临时表，灌进迁移里的初始数据和测试环境的种子
 * （原型里的生产厂家和品牌）。被测的 {@link JdbcDictSourceStore} 用业务后台服务的真实账号（sdp_biz）连库，表名全部指到临时表，
 * 不动正式的表。临时表由迁移账号建和删。
 *
 * <p>“变更生效”在这里是：用业务账号在一个事务里改内容、再用正式的 {@link DictVersionService#bump} 涨版本号——
 * 和主数据变更流程生效时做的一样（MasterChangeActivator），只是不走变更单。真的变更单一种一种走过去的在
 * MasterChangeModuleOpsIT 里。
 */
final class DictItDb implements AutoCloseable {

    static final SdpTestEnv ENV = SdpTestEnv.get();
    static final String BIZ_ACCOUNT = "sdp_biz";

    private static final String MIGRATION_DIR = "deploy/migration/tidb/biz/";
    private static final List<String> SCRIPTS = List.of("V40__md_region.sql", "V41__md_region_sync.sql",
            "V70__md_category.sql", "V71__md_dimension_template.sql", "V72__md_dimension_template_dim.sql",
            "V73__md_product.sql", "V74__md_product_config.sql", "V75__md_product_unit_conv.sql",
            "V76__md_product_compat.sql", "V110__md_dim_def.sql", "V111__md_dim_band.sql",
            "V112__md_dim_std_value.sql", "V113__md_dim_std_alias.sql", "V114__md_dim_dn_map.sql",
            "V115__md_dim_merge_group.sql", "V116__md_dim_theory_weight.sql", "V120__md_material_grade.sql",
            "V121__md_material_alias.sql", "V122__md_mill.sql", "V123__md_brand.sql", "V124__md_brand_category.sql",
            "V125__md_brand_alias.sql", "V161__md_dict_version.sql", "V162__md_dict_version_log.sql");
    private static final List<String> SEEDS = List.of(MIGRATION_DIR + "V46__md_region_seed.sql",
            MIGRATION_DIR + "V78__md_category_seed.sql", MIGRATION_DIR + "V118__md_dim_seed.sql",
            MIGRATION_DIR + "V127__md_material_seed.sql", MIGRATION_DIR + "V163__md_dict_version_seed.sql",
            "deploy/seed/tidb/30-mill-brand.sql");
    private static final Pattern CREATE = Pattern.compile("^CREATE TABLE (md_[a-z0-9_]+) ");

    private final String prefix;
    /** 正式的表名到临时表名。名字长的在前：替换表名时不会把长名字的前半截换掉。 */
    private final Map<String, String> itNames = new LinkedHashMap<>();
    private final List<String> creates = new ArrayList<>();
    private List<String> seed = List.of();
    private final AtomicInteger changeNo = new AtomicInteger();

    final HikariDataSource adminSource;
    final HikariDataSource bizSource;
    /** 迁移账号：只用来建表、删表、灌初始数据、看执行计划的统计信息。 */
    final JdbcTemplate admin;
    /** 业务后台服务的账号：被测的组件都用它。 */
    final JdbcTemplate biz;
    final TransactionTemplate bizTransaction;
    final JdbcDictSourceStore store;
    final DictVersionService versions;

    /**
     * @param tag 这一组临时表的名字里用的一段，每个测试类用自己的，互不相干
     */
    DictItDb(String tag) {
        ENV.requireUp();
        prefix = "it_dic_" + tag + "_";
        for (String script : SCRIPTS) {
            for (String statement : statements(MIGRATION_DIR + script)) {
                Matcher matcher = CREATE.matcher(statement);
                assertThat(matcher.find()).as(script + " 里只应该有建表语句：" + statement.lines().findFirst().orElse(""))
                        .isTrue();
                creates.add(statement);
                itNames.put(matcher.group(1),
                        SdpTestEnv.requireItName(prefix + matcher.group(1).substring("md_".length())));
            }
        }
        List<String> longestFirst = new ArrayList<>(itNames.keySet());
        longestFirst.sort(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()));
        Map<String, String> ordered = new LinkedHashMap<>();
        longestFirst.forEach(name -> ordered.put(name, itNames.get(name)));
        itNames.clear();
        itNames.putAll(ordered);

        adminSource = source(ENV.tidbAdminAccount(), 2);
        bizSource = source(BIZ_ACCOUNT, 8);
        admin = new JdbcTemplate(adminSource);
        biz = new JdbcTemplate(bizSource);
        bizTransaction = new TransactionTemplate(new DataSourceTransactionManager(bizSource));
        store = new JdbcDictSourceStore(biz, names());
        versions = new DictVersionService(new JdbcDictVersionStore(biz, t("md_dict_version"),
                t("md_dict_version_log")));
    }

    /** 被测的 Store 用的 23 个表名，全部是临时表。 */
    JdbcDictSourceStore.Names names() {
        return new JdbcDictSourceStore.Names(t("md_dict_version"), t("md_region_sync"), t("md_category"),
                t("md_product"), t("md_dimension_template"), t("md_dimension_template_dim"),
                t("md_product_unit_conv"), t("md_dim_def"), t("md_dim_band_scheme"), t("md_dim_band"),
                t("md_dim_band_member"), t("md_dim_std_value"), t("md_dim_std_alias"), t("md_dim_dn_map"),
                t("md_dim_merge_group"), t("md_dim_theory_weight"), t("md_material_grade"), t("md_material_alias"),
                t("md_mill"), t("md_brand"), t("md_brand_category"), t("md_brand_alias"), t("md_region"));
    }

    /** 读字典的入口，和应用里装配的一样：版本号和内容在业务库的一个事务里读。 */
    DictAssembler assembler() {
        return new DictAssembler(store, bizTransaction);
    }

    private static HikariDataSource source(String account, int poolSize) {
        HikariDataSource source = new HikariDataSource();
        source.setJdbcUrl(ENV.tidbUrl(SdpDatabase.BIZ));
        source.setUsername(account);
        source.setPassword(ENV.tidbPassword(account));
        source.setMaximumPoolSize(poolSize);
        source.setMinimumIdle(0);
        source.setPoolName("it-dic-" + account);
        // 和应用的连接一样按东八区（SdpDataSourceFactory）
        source.addDataSourceProperty("connectionTimeZone", "Asia/Shanghai");
        source.addDataSourceProperty("forceConnectionTimeZoneToSession", "true");
        return source;
    }

    /** 建表并灌进初始数据。 */
    void create() {
        drop();
        for (String statement : creates) {
            admin.execute(renamed(statement));
        }
        List<String> inserts = new ArrayList<>();
        for (String script : SEEDS) {
            for (String statement : statements(script)) {
                String renamed = renamed(statement);
                assertThat(renamed).as(script + " 里只应该有往这些表里插入的语句")
                        .matches("(?s)INSERT (IGNORE )?INTO " + prefix + ".*");
                assertThat(renamed).as("表名都换成了临时表").doesNotContainPattern("\\bmd_[a-z]");
                inserts.add(renamed);
            }
        }
        seed = List.copyOf(inserts);
        seed.forEach(admin::execute);
    }

    /** 把这些表恢复成初始数据。 */
    void restore() {
        for (String table : itNames.values()) {
            admin.execute("TRUNCATE TABLE " + table);
        }
        seed.forEach(admin::execute);
    }

    void drop() {
        for (String table : itNames.values()) {
            admin.execute("DROP TABLE IF EXISTS " + table);
        }
    }

    /** 这一组临时表还在库里的有几张。 */
    int tablesLeft() {
        return admin.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() "
                + "AND table_name LIKE ?", Integer.class, prefix.replace("_", "\\_") + "%");
    }

    /** 临时表的名字。 */
    String t(String table) {
        String name = itNames.get(table);
        if (name == null) {
            throw new IllegalArgumentException(table);
        }
        return name;
    }

    List<String> tables() {
        return List.copyOf(itNames.keySet());
    }

    /**
     * 一次变更生效：在业务库的一个事务里改内容、涨这几种字典的版本号。返回这次用的变更单号。
     */
    String activate(List<DictType> types, Runnable change) {
        String ref = "IT-T-M1-06-" + changeNo.incrementAndGet();
        bizTransaction.executeWithoutResult(status -> {
            change.run();
            versions.bump(types, ref, LocalDateTime.now());
        });
        return ref;
    }

    private static List<String> statements(String script) {
        String text;
        try {
            text = Files.readString(ENV.repoRoot().resolve(script), StandardCharsets.UTF_8);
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

    /** 删掉临时表，确认一张都没有留下，再关连接。 */
    @Override
    public void close() {
        try {
            drop();
            assertThat(tablesLeft()).as(prefix + " 开头的临时表都删掉了").isZero();
        } finally {
            bizSource.close();
            adminSource.close();
        }
    }
}
