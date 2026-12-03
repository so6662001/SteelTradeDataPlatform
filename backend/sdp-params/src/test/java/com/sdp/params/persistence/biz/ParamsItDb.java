package com.sdp.params.persistence.biz;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.params.EffectiveStores;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Properties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 集成测试用的业务库辅助：照正式的迁移脚本建 it_params_ 开头的临时表（结构永远和正式的一样），
 * 被测的代码用应用自己的账号连库。临时表由迁移账号建和删，不动正式的表。
 */
public final class ParamsItDb {

    static final SdpTestEnv ENV = SdpTestEnv.get();

    private static final String CHANGE_SCRIPT = "deploy/migration/tidb/biz/V30__param_change.sql";
    /** 建表以后改过 param_change 的迁移脚本，按版本号的先后。 */
    private static final List<String> CHANGE_ALTER_SCRIPTS = List.of(
            "deploy/migration/tidb/biz/V60__param_change_notice.sql",
            "deploy/migration/tidb/biz/V61__param_change_notice_index.sql",
            "deploy/migration/tidb/biz/V240__param_change_pair.sql",
            "deploy/migration/tidb/biz/V241__param_change_pair_index.sql",
            "deploy/migration/tidb/biz/V270__param_change_rework_columns.sql",
            "deploy/migration/tidb/biz/V271__param_change_no_holder_index.sql",
            "deploy/migration/tidb/biz/V272__param_change_no_single_drop.sql",
            "deploy/migration/tidb/biz/V283__param_change_impact.sql");
    private static final String EFFECTIVE_SCRIPT = "deploy/migration/tidb/biz/V31__param_effective.sql";
    private static final String RULE_SCRIPT = "deploy/migration/tidb/biz/V32__param_rule_effective.sql";

    private ParamsItDb() {
    }

    /** 一套临时表，名字以 it_params_ 加上 name 开头。 */
    public record Tables(String change, String effective, String rule) {

        public void drop() {
            JdbcTemplate admin = admin();
            for (String table : new String[] {change, effective, rule}) {
                admin.execute("DROP TABLE IF EXISTS " + SdpTestEnv.requireItName(table));
            }
        }

        public void truncate() {
            JdbcTemplate admin = admin();
            for (String table : new String[] {change, effective, rule}) {
                admin.execute("TRUNCATE TABLE " + SdpTestEnv.requireItName(table));
            }
        }

        public JdbcParamChangeStore changeStore(JdbcTemplate jdbc) {
            return new JdbcParamChangeStore(jdbc, change);
        }

        public EffectiveStores effectiveStores(JdbcTemplate jdbc) {
            return new EffectiveStores(new JdbcParamEffectiveStore(jdbc, effective),
                    new JdbcParamEffectiveStore(jdbc, rule));
        }
    }

    public static Tables create(String name) {
        return createWithPrefix("it_params_" + name);
    }

    /** 一套临时表，名字以 it_par_ 加上 name 开头（“两项一起改”的测试用的）。 */
    public static Tables createPar(String name) {
        return createWithPrefix("it_par_" + name);
    }

    private static Tables createWithPrefix(String prefix) {
        Tables tables = new Tables(prefix + "_change", prefix + "_effective", prefix + "_rule");
        createLike(CHANGE_SCRIPT, "param_change", tables.change());
        for (String script : CHANGE_ALTER_SCRIPTS) {
            alterLike(script, "param_change", tables.change());
        }
        createLike(EFFECTIVE_SCRIPT, "param_effective", tables.effective());
        createLike(RULE_SCRIPT, "param_rule_effective", tables.rule());
        return tables;
    }

    /** 迁移账号连业务库。只用来建表、删表、造数据、读回来核对。 */
    public static JdbcTemplate admin() {
        return as(ENV.tidbAdminAccount());
    }

    /** 某个应用的真实账号连业务库。 */
    public static JdbcTemplate as(SdpApp app) {
        return as(app.transactionalAccount());
    }

    public static JdbcTemplate as(String account) {
        ENV.requireUp();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(ENV.tidbUrl(SdpDatabase.BIZ), account,
                ENV.tidbPassword(account));
        Properties properties = new Properties();
        properties.setProperty("connectTimeout", "5000");
        properties.setProperty("socketTimeout", "60000");
        properties.setProperty("characterEncoding", "UTF-8");
        properties.setProperty("connectionTimeZone", "Asia/Shanghai");
        properties.setProperty("forceConnectionTimeZoneToSession", "true");
        dataSource.setConnectionProperties(properties);
        return new JdbcTemplate(dataSource);
    }

    public static TransactionTemplate transaction(JdbcTemplate jdbc) {
        return new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
    }

    /**
     * 在临时表上执行一条改数据的迁移脚本（脚本里只有一条语句、只碰 table 这一张表），表名换成临时表的。
     *
     * @return 改到的行数
     */
    public static int runDataScript(String script, String table, String itTable) {
        SdpTestEnv.requireItName(itTable);
        String sql;
        try {
            sql = Files.readString(ENV.repoRoot().resolve(script), StandardCharsets.UTF_8)
                    .replaceAll("(?m)^\\s*--.*$", "").trim().replaceAll(";$", "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (!sql.startsWith("UPDATE " + table) || sql.contains(";")) {
            throw new IllegalStateException(script + " 应当只有一条 UPDATE " + table + " 的语句");
        }
        return admin().update(sql.replaceAll("\\b" + table + "\\b", itTable));
    }

    /** 照后来改表的迁移脚本把临时表也改一遍。 */
    private static void alterLike(String script, String table, String itTable) {
        SdpTestEnv.requireItName(itTable);
        String ddl;
        try {
            ddl = Files.readString(ENV.repoRoot().resolve(script), StandardCharsets.UTF_8)
                    .replaceAll("(?m)^\\s*--.*$", "").trim().replaceAll(";$", "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String head = "ALTER TABLE " + table + "\n";
        if (!ddl.startsWith(head) || ddl.contains(";")) {
            throw new IllegalStateException(script + " 应当只有一条 ALTER TABLE " + table + " 的语句");
        }
        admin().execute("ALTER TABLE " + itTable + "\n" + ddl.substring(head.length()));
    }

    private static void createLike(String script, String table, String itTable) {
        SdpTestEnv.requireItName(itTable);
        String ddl;
        try {
            ddl = Files.readString(ENV.repoRoot().resolve(script), StandardCharsets.UTF_8)
                    .replaceAll("(?m)^\\s*--.*$", "").trim().replaceAll(";$", "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String head = "CREATE TABLE " + table + " (";
        if (!ddl.contains(head) || ddl.contains(";")) {
            throw new IllegalStateException(script + " 应当只有一条 CREATE TABLE " + table + " 的语句");
        }
        JdbcTemplate admin = admin();
        admin.execute("DROP TABLE IF EXISTS " + itTable);
        admin.execute(ddl.replace(head, "CREATE TABLE " + itTable + " ("));
    }
}
