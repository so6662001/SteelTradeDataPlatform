package com.sdp.params.persistence.biz;

import com.sdp.common.app.SdpDatabase;
import com.sdp.params.ParamChangeStore;
import com.sdp.params.ParamEffectiveStore;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * 业务后台的应用级测试用的临时表：照正式的迁移脚本建三张 it_params_ 开头的表，让应用里的参数中心读写它们，
 * 不动正式的 param_change、param_effective、param_rule_effective（那里面是整个环境共用的平台参数）。
 *
 * <p>放在这个包里是因为存取类带表名的构造器只在包内可见（正式代码不能随便换表名）。
 */
public final class ParamApiItTables {

    private static final SdpTestEnv ENV = SdpTestEnv.get();
    private static final List<String[]> SCRIPTS = List.of(
            new String[] {"deploy/migration/tidb/biz/V30__param_change.sql", "param_change", "change"},
            new String[] {"deploy/migration/tidb/biz/V31__param_effective.sql", "param_effective", "effective"},
            new String[] {"deploy/migration/tidb/biz/V32__param_rule_effective.sql", "param_rule_effective", "rule"});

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
    private final String prefix;

    /** @param name 这组表的名字，表名是 it_params_ 加上它再加上 _change、_effective、_rule */
    public ParamApiItTables(String name) {
        this("it_params_", name);
    }

    private ParamApiItTables(String head, String name) {
        this.prefix = SdpTestEnv.requireItName(head + name);
    }

    /** 表名以 it_par_ 加上 name 开头的一组（“一起改”的测试用的）。 */
    public static ParamApiItTables par(String name) {
        return new ParamApiItTables("it_par_", name);
    }

    /** 用迁移账号建表；已经有就先删掉。 */
    public void create() {
        JdbcTemplate admin = admin();
        for (String[] script : SCRIPTS) {
            String ddl;
            try {
                ddl = Files.readString(ENV.repoRoot().resolve(script[0]), StandardCharsets.UTF_8)
                        .replaceAll("(?m)^\\s*--.*$", "").trim().replaceAll(";$", "");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            String head = "CREATE TABLE " + script[1] + " (";
            if (!ddl.contains(head) || ddl.contains(";")) {
                throw new IllegalStateException(script[0] + " 应当只有一条 CREATE TABLE " + script[1] + " 的语句");
            }
            String table = prefix + "_" + script[2];
            admin.execute("DROP TABLE IF EXISTS " + table);
            admin.execute(ddl.replace(head, "CREATE TABLE " + table + " ("));
        }
        for (String script : CHANGE_ALTER_SCRIPTS) {
            alter(admin, script, "param_change", prefix + "_change");
        }
    }

    /** 照后来改表的迁移脚本把临时表也改一遍。 */
    private static void alter(JdbcTemplate admin, String script, String table, String itTable) {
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
        admin.execute("ALTER TABLE " + itTable + "\n" + ddl.substring(head.length()));
    }

    public void truncate() {
        JdbcTemplate admin = admin();
        for (String[] script : SCRIPTS) {
            admin.execute("TRUNCATE TABLE " + prefix + "_" + script[2]);
        }
    }

    public void drop() {
        JdbcTemplate admin = admin();
        for (String[] script : SCRIPTS) {
            admin.execute("DROP TABLE IF EXISTS " + prefix + "_" + script[2]);
        }
    }

    public ParamChangeStore changeStore(JdbcTemplate jdbc) {
        return new JdbcParamChangeStore(jdbc, prefix + "_change");
    }

    public ParamEffectiveStore platformStore(JdbcTemplate jdbc) {
        return new JdbcParamEffectiveStore(jdbc, prefix + "_effective");
    }

    public ParamEffectiveStore ruleStore(JdbcTemplate jdbc) {
        return new JdbcParamEffectiveStore(jdbc, prefix + "_rule");
    }

    private static JdbcTemplate admin() {
        ENV.requireUp();
        String account = ENV.tidbAdminAccount();
        return new JdbcTemplate(new DriverManagerDataSource(ENV.tidbUrl(SdpDatabase.BIZ), account,
                ENV.tidbPassword(account)));
    }
}
