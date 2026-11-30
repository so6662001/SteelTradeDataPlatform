package com.sdp.datagen;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpDatabase;
import com.sdp.common.datasource.SdpDataSourceFactory;
import com.sdp.common.datasource.SdpDataSourceSettings;
import com.sdp.datagen.core.GenStore;
import com.sdp.datagen.core.ReferenceData;
import com.sdp.datagen.core.TableSpec;
import com.sdp.datagen.persistence.biz.BizGenDatabase;
import com.sdp.datagen.persistence.biz.BizGenTables;
import com.sdp.datagen.persistence.biz.JdbcBizGenStore;
import com.sdp.datagen.persistence.biz.JdbcRegionSource;
import com.sdp.testsupport.env.SdpTestEnv;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 集成测试用的业务库辅助：照正式的迁移脚本建 it_datagen_ 开头的七张临时表，用完删掉，不往正式的表里写。
 * 行政区划字典不建临时表：造数工具只读它，读的就是正式的那张。
 *
 * <p>被测的代码用业务后台服务的真实账号，连接由数据访问基座的工厂建，和造数工具正式运行时一样；
 * 建表、删表、放“别人的数据”、读回来核对用迁移账号。
 */
final class DatagenItDb implements AutoCloseable {

    static final SdpTestEnv ENV = SdpTestEnv.get();

    /** 表名和它的迁移脚本。 */
    private static final Map<String, String> SCRIPTS = new LinkedHashMap<>();

    static {
        SCRIPTS.put("enterprise", "V50__enterprise.sql");
        SCRIPTS.put("enterprise_downstream_status", "V51__enterprise_downstream_status.sql");
        SCRIPTS.put("enterprise_status_event", "V52__enterprise_status_event.sql");
        SCRIPTS.put("buyer", "V53__buyer.sql");
        SCRIPTS.put("buyer_member", "V54__buyer_member.sql");
        SCRIPTS.put("md_warehouse", "V43__md_warehouse.sql");
        SCRIPTS.put("md_warehouse_alias", "V44__md_warehouse_alias.sql");
    }

    private final String prefix;
    private final BizGenTables tables;
    private final HikariDataSource adminDataSource;
    private final HikariDataSource appDataSource;
    private final JdbcTemplate admin;
    private final JdbcTemplate app;
    private final TransactionTemplate appTransaction;

    private DatagenItDb(String prefix) {
        ENV.requireUp();
        if (!prefix.matches("it_datagen_[a-z0-9]+_")) {
            throw new IllegalArgumentException("临时表的前缀要是 it_datagen_某某_ 的样子：" + prefix);
        }
        this.prefix = prefix;
        this.tables = BizGenTables.withPrefix(prefix);
        this.adminDataSource = dataSource(ENV.tidbAdminAccount(), 2);
        this.appDataSource = dataSource(BizGenDatabase.ACCOUNT, 6);
        this.admin = new JdbcTemplate(adminDataSource);
        this.app = new JdbcTemplate(appDataSource);
        this.appTransaction = new TransactionTemplate(new DataSourceTransactionManager(appDataSource));
    }

    /** 建一套七张临时表。prefix 例如 it_datagen_lc_。 */
    static DatagenItDb create(String prefix) {
        DatagenItDb db = new DatagenItDb(prefix);
        SCRIPTS.forEach((table, script) -> {
            String ddl = read("deploy/migration/tidb/biz/" + script).replaceAll("(?m)^\\s*--.*$", "").trim()
                    .replaceAll(";$", "");
            String head = "CREATE TABLE " + table + " (";
            assertThat(ddl).as(script + " 应当只有一条建表语句").startsWith(head).doesNotContain(";");
            String itTable = SdpTestEnv.requireItName(prefix + table);
            db.admin.execute("DROP TABLE IF EXISTS " + itTable);
            db.admin.execute(ddl.replace(head, "CREATE TABLE " + itTable + " ("));
        });
        return db;
    }

    private static String read(String path) {
        try {
            return Files.readString(ENV.repoRoot().resolve(path), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static HikariDataSource dataSource(String account, int poolSize) {
        SdpDataSourceSettings settings = new SdpDataSourceSettings();
        settings.setUrl(ENV.tidbUrl(SdpDatabase.BIZ));
        settings.setUsername(account);
        settings.setPassword(ENV.tidbPassword(account));
        settings.setMaxPoolSize(poolSize);
        settings.setMinIdle(0);
        settings.setQueryTimeout(Duration.ofSeconds(60));
        return SdpDataSourceFactory.create(SdpDatabase.BIZ, settings);
    }

    BizGenTables tables() {
        return tables;
    }

    String prefix() {
        return prefix;
    }

    /** 造数工具落库的那一半，写的是临时表。 */
    GenStore store(int batchRows) {
        return new JdbcBizGenStore(app, appTransaction, tables, batchRows);
    }

    /** 造数工具读行政区划的那一半，读的是正式的表。 */
    ReferenceData reference() {
        return new JdbcRegionSource(app, tables);
    }

    /** 业务后台服务的账号。企业模块、主数据模块自己的读法用它。 */
    JdbcTemplate app() {
        return app;
    }

    /** 迁移账号。只用来放“别人的数据”、读回来核对。 */
    JdbcTemplate admin() {
        return admin;
    }

    String table(TableSpec spec) {
        return SdpTestEnv.requireItName(prefix + spec.name());
    }

    long count(TableSpec spec) {
        Long count = admin.queryForObject("SELECT COUNT(*) FROM " + table(spec), Long.class);
        return count == null ? 0 : count;
    }

    /** 用迁移账号放一行进去（“别人的数据”）。 */
    void insert(TableSpec spec, Object... row) {
        assertThat(row).hasSize(spec.columns().size());
        admin.update("INSERT INTO " + table(spec) + " (" + String.join(", ", spec.columns()) + ") VALUES ("
                + String.join(", ", Collections.nCopies(row.length, "?")) + ")", row);
    }

    /** 一张临时表里的全部行，每行变成文字（写法和 {@link #text(Object[])} 一样），排好序。 */
    List<String> rows(TableSpec spec) {
        List<String> rows = new ArrayList<>(admin.query("SELECT " + String.join(", ", spec.columns()) + " FROM "
                + table(spec), (rs, rowNum) -> {
                    Object[] row = new Object[spec.columns().size()];
                    for (int i = 0; i < row.length; i++) {
                        row[i] = rs.getObject(i + 1);
                    }
                    return text(row);
                }));
        Collections.sort(rows);
        return rows;
    }

    /** 一行变成文字：数字都按整数写，是否按 1、0 写，时间写到它有的精度。造出来的行和读回来的行用同一种写法才能比。 */
    static String text(Object[] row) {
        List<String> values = new ArrayList<>();
        for (Object value : row) {
            if (value == null) {
                values.add("null");
            } else if (value instanceof Boolean flag) {
                values.add(flag ? "1" : "0");
            } else if (value instanceof Number number) {
                values.add(Long.toString(number.longValue()));
            } else if (value instanceof Timestamp timestamp) {
                values.add(timestamp.toLocalDateTime().toString());
            } else if (value instanceof LocalDateTime time) {
                values.add(time.toString());
            } else {
                values.add(value.toString());
            }
        }
        return values.toString();
    }

    static List<String> text(List<Object[]> rows) {
        return rows.stream().map(DatagenItDb::text).sorted().toList();
    }

    /** 清空七张临时表。 */
    void truncate() {
        SCRIPTS.keySet().forEach(table -> admin.execute("TRUNCATE TABLE " + SdpTestEnv.requireItName(prefix + table)));
    }

    /** 删掉临时表、关掉连接。 */
    @Override
    public void close() {
        try {
            SCRIPTS.keySet().forEach(
                    table -> admin.execute("DROP TABLE IF EXISTS " + SdpTestEnv.requireItName(prefix + table)));
        } finally {
            appDataSource.close();
            adminDataSource.close();
        }
    }
}
