package com.sdp.masterdata.dict.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.dict.DictAssembler;
import com.sdp.masterdata.dict.DictContent;
import com.sdp.masterdata.dict.DictJson;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 字典下发接进开放接入网关以后的表级授权（deploy/init/tidb/90-table-grants.sql 里 T-M1-06 第二步的一段），用真实的账号核对：
 * 开放接入网关的账号（sdp_gateway）对字典读的 23 张主数据表只能查询，九种字典都装配得出来；一张都写不了；
 * 品牌归属企业的三列读不到；字典用不到的主数据表（版本记录、变更单）读不到。
 *
 * <p>用的是正式表，只读：网关的账号本来就写不了，迁移账号在这里只用来读一份对照，一行都不写。
 */
@SdpIntegrationTest
class DictGatewayGrantsIT {

    private static final SdpTestEnv ENV = SdpTestEnv.get();
    private static final String GATEWAY = SdpApp.GATEWAY.transactionalAccount();

    /** 整表只读的 21 张。 */
    private static final List<String> WHOLE_TABLES = List.of("md_dict_version", "md_region_sync", "md_category",
            "md_product", "md_dimension_template", "md_dimension_template_dim", "md_product_unit_conv", "md_dim_def",
            "md_dim_band_scheme", "md_dim_band", "md_dim_band_member", "md_dim_std_value", "md_dim_dn_map",
            "md_dim_merge_group", "md_dim_theory_weight", "md_material_grade", "md_material_alias", "md_mill",
            "md_brand_category", "md_brand_alias", "md_region");
    /** 按列只读的 2 张。 */
    private static final String BRAND_GRANT = "GRANT SELECT(`brand_id`, `mill_id`, `name`, `standard_value`, `status`) "
            + "ON `sdp_biz`.`md_brand` TO 'sdp_gateway'@'%'";
    private static final String ALIAS_GRANT = "GRANT SELECT(`alias_id`, `alias_text`, `enterprise_id`, `value_id`) "
            + "ON `sdp_biz`.`md_dim_std_alias` TO 'sdp_gateway'@'%'";

    private static HikariDataSource adminDataSource;
    private static HikariDataSource gatewayDataSource;
    private static JdbcTemplate admin;
    private static JdbcTemplate gateway;

    @BeforeAll
    static void connect() {
        ENV.requireUp();
        adminDataSource = source(ENV.tidbAdminAccount());
        gatewayDataSource = source(GATEWAY);
        admin = new JdbcTemplate(adminDataSource);
        gateway = new JdbcTemplate(gatewayDataSource);
    }

    @AfterAll
    static void close() {
        for (HikariDataSource dataSource : new HikariDataSource[] {adminDataSource, gatewayDataSource}) {
            if (dataSource != null) {
                dataSource.close();
            }
        }
    }

    private static HikariDataSource source(String account) {
        HikariDataSource source = new HikariDataSource();
        source.setJdbcUrl(ENV.tidbUrl(SdpDatabase.BIZ));
        source.setUsername(account);
        source.setPassword(ENV.tidbPassword(account));
        source.setMaximumPoolSize(2);
        source.setMinimumIdle(0);
        source.setPoolName("it-dic-grants-" + account);
        source.addDataSourceProperty("connectionTimeZone", "Asia/Shanghai");
        source.addDataSourceProperty("forceConnectionTimeZoneToSession", "true");
        return source;
    }

    private static DictAssembler assembler(JdbcTemplate jdbc, HikariDataSource dataSource) {
        return new DictAssembler(new JdbcDictSourceStore(jdbc),
                new TransactionTemplate(new DataSourceTransactionManager(dataSource)));
    }

    private static void assertDenied(String what, ThrowingCallable call) {
        assertThatThrownBy(call).as(what).isInstanceOf(DataAccessException.class).rootCause()
                .hasMessageContaining("command denied");
    }

    static List<String> allTables() {
        List<String> tables = new ArrayList<>(WHOLE_TABLES);
        tables.add("md_brand");
        tables.add("md_dim_std_alias");
        return tables;
    }

    // ------------------------------------------------------------ 读得了

    @ParameterizedTest
    @EnumSource(DictType.class)
    void 网关的账号_用给它的查询授权_九种字典都装配得出来_和迁移账号读出来的一样(DictType type) {
        DictContent byGateway = assembler(gateway, gatewayDataSource).load(type);
        DictContent byAdmin = assembler(admin, adminDataSource).load(type);

        assertThat(byGateway.items()).as(type.code() + " 的条目").isNotEmpty();
        assertThat(byGateway.version()).isEqualTo(byAdmin.version());
        DictJson json = new DictJson();
        assertThat(json.write(byGateway)).isEqualTo(json.write(byAdmin));
    }

    @Test
    void 字典读的正好是这23张表() {
        assertThat(allTables()).hasSize(23).doesNotHaveDuplicates();
        JdbcDictSourceStore.Names names = JdbcDictSourceStore.Names.DEFAULTS;
        assertThat(List.of(names.version(), names.sync(), names.category(), names.product(), names.template(),
                names.templateDim(), names.conversion(), names.def(), names.scheme(), names.band(), names.member(),
                names.value(), names.alias(), names.dnMap(), names.mergeGroup(), names.weight(), names.grade(),
                names.gradeAlias(), names.mill(), names.brand(), names.brandCategory(), names.brandAlias(),
                names.region())).containsExactlyInAnyOrderElementsOf(allTables());
    }

    // ------------------------------------------------------------ 写不了

    @ParameterizedTest
    @MethodSource("allTables")
    void 网关的账号_这23张表一张都不能插入_更新_删除_清空(String table) {
        String firstColumn = admin.queryForObject("SELECT column_name FROM information_schema.columns "
                + "WHERE table_schema = DATABASE() AND table_name = ? AND ordinal_position = 1", String.class, table);
        long before = admin.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);

        assertDenied("网关插入 " + table, () -> gateway.update("INSERT INTO " + table + " (" + firstColumn
                + ") VALUES (NULL)"));
        assertDenied("网关改 " + table, () -> gateway.update("UPDATE " + table + " SET " + firstColumn + " = "
                + firstColumn + " WHERE 1 = 0"));
        assertDenied("网关删 " + table, () -> gateway.update("DELETE FROM " + table + " WHERE 1 = 0"));
        assertDenied("网关清空 " + table, () -> gateway.execute("TRUNCATE TABLE " + table));
        assertDenied("网关改表结构 " + table, () -> gateway.execute("ALTER TABLE " + table
                + " ADD COLUMN it_dic_probe INT NULL"));

        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + table, Long.class)).as(table + " 的行数没有变")
                .isEqualTo(before);
    }

    // ------------------------------------------------------------ 按列给的两张

    @Test
    void 品牌表_网关的账号只读得了下发要用的五列_品牌归属企业的三列读_筛选_排序都被拒绝() {
        assertThat(gateway.queryForList("SELECT brand_id, mill_id, name, standard_value FROM md_brand "
                + "WHERE brand_id > 0 AND status = 'ENABLED'")).isNotEmpty();

        for (String column : List.of("owner_enterprise_id", "owner_basis", "link_note", "created_by", "updated_by",
                "row_version")) {
            assertThatThrownBy(() -> gateway.queryForList("SELECT brand_id, " + column
                    + " FROM md_brand WHERE brand_id > 0")).as("读 " + column).rootCause()
                    .hasMessageContaining("command denied").hasMessageContaining(column);
        }
        assertDenied("按归属企业筛选", () -> gateway.queryForList(
                "SELECT brand_id FROM md_brand WHERE owner_enterprise_id IS NOT NULL"));
        assertDenied("按归属企业排序", () -> gateway.queryForList(
                "SELECT brand_id FROM md_brand WHERE brand_id > 0 ORDER BY owner_enterprise_id"));
        assertDenied("数有归属企业的品牌", () -> gateway.queryForList(
                "SELECT COUNT(owner_enterprise_id) FROM md_brand WHERE brand_id > 0"));
        assertDenied("读全部的列", () -> gateway.queryForList("SELECT * FROM md_brand WHERE brand_id > 0"));
    }

    @Test
    void 取值别名表_网关的账号只读得了下发要用的四列_代码里只读对全部企业起作用的行() {
        assertThat(gateway.queryForList("SELECT alias_id, value_id, alias_text FROM md_dim_std_alias "
                + "WHERE alias_id > 0 AND enterprise_id = 0")).isNotNull();

        for (String column : List.of("product_id", "dim_id", "match_key", "created_by")) {
            assertThatThrownBy(() -> gateway.queryForList("SELECT alias_id, " + column
                    + " FROM md_dim_std_alias WHERE alias_id > 0")).as("读 " + column).rootCause()
                    .hasMessageContaining("command denied").hasMessageContaining(column);
        }
        assertDenied("读全部的列", () -> gateway.queryForList("SELECT * FROM md_dim_std_alias WHERE alias_id > 0"));
        // 授权管不到行：只对一家企业起作用的别名靠这个条件挡住。读别名的语句一共一条，条件写在里面
        assertThat(new JdbcDictSourceStore(gateway).sharedStdAliasesSql()).contains("enterprise_id = 0");
    }

    // ------------------------------------------------------------ 没给的

    @Test
    void 字典用不到的主数据表_网关的账号读不了() {
        for (String table : List.of("md_dict_version_log", "md_product_config", "md_product_compat", "md_dim_rollup",
                "md_warehouse", "md_warehouse_alias")) {
            assertThat(admin.queryForObject("SELECT COUNT(*) FROM information_schema.tables "
                    + "WHERE table_schema = DATABASE() AND table_name = ?", Integer.class, table))
                    .as("表 " + table + " 存在").isEqualTo(1);
            // 读的语句要点到列：这个版本的 TiDB 对一列都不引用的查询不检查表的查询权限（OQ-064）
            String firstColumn = admin.queryForObject("SELECT column_name FROM information_schema.columns "
                    + "WHERE table_schema = DATABASE() AND table_name = ? AND ordinal_position = 1", String.class,
                    table);
            assertDenied("网关读 " + table, () -> gateway.queryForList("SELECT " + firstColumn + " FROM " + table
                    + " LIMIT 1"));
        }
    }

    // ------------------------------------------------------------ 逐条

    /** 账号看自己的授权（迁移账号看不了别人的）。 */
    @Test
    void 库里实际的授权_网关对主数据的表正好是这23条查询_其中两条按列() {
        List<String> expected = new ArrayList<>();
        WHOLE_TABLES.forEach(table -> expected.add("GRANT SELECT ON `sdp_biz`.`" + table + "` TO 'sdp_gateway'@'%'"));
        expected.add(BRAND_GRANT);
        expected.add(ALIAS_GRANT);

        assertThat(gateway.queryForList("SHOW GRANTS", String.class).stream()
                .filter(line -> line.contains("`md_")).toList()).containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    void 网关的账号对业务库还是只读_除了发号要用的租约表_没有任何表能写() {
        List<String> writable = gateway.queryForList("SHOW GRANTS", String.class).stream()
                .filter(line -> line.matches(".*\\b(INSERT|UPDATE|DELETE|ALL PRIVILEGES|CREATE|DROP|ALTER)\\b.*"))
                .toList();
        assertThat(writable).containsExactly(
                "GRANT SELECT,INSERT,UPDATE ON `sdp_biz`.`sys_worker_lease` TO 'sdp_gateway'@'%'");
    }

    @Test
    void 授权脚本里_网关对主数据的表也正好是这23条_列按字母顺序写() {
        List<String> script;
        try {
            script = Files.readAllLines(ENV.repoRoot().resolve("deploy/init/tidb/90-table-grants.sql"),
                    StandardCharsets.UTF_8).stream()
                    .filter(line -> line.startsWith("GRANT ") && line.contains("sdp_biz.md_")
                            && line.contains("'sdp_gateway'")).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<String> expected = new ArrayList<>();
        WHOLE_TABLES.forEach(table -> expected.add("GRANT SELECT ON sdp_biz." + table + " TO 'sdp_gateway'@'%';"));
        expected.add("GRANT SELECT (brand_id, mill_id, name, standard_value, status) ON sdp_biz.md_brand "
                + "TO 'sdp_gateway'@'%';");
        expected.add("GRANT SELECT (alias_id, alias_text, enterprise_id, value_id) ON sdp_biz.md_dim_std_alias "
                + "TO 'sdp_gateway'@'%';");

        assertThat(script).containsExactlyInAnyOrderElementsOf(expected);
    }
}
