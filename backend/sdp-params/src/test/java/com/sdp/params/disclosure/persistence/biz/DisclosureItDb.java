package com.sdp.params.disclosure.persistence.biz;

import com.sdp.params.persistence.biz.ParamsItDb;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 分品类披露粒度的集成测试用的临时表：照正式的迁移脚本建 it_dsc_ 开头的表（结构永远和正式的一样），
 * 披露粒度的两张，加上参数中心的三张（变更单、平台参数、规则内容）。临时表由迁移账号建和删，不动正式的表。
 */
public final class DisclosureItDb {

    private static final SdpTestEnv ENV = SdpTestEnv.get();
    private static final String DIR = "deploy/migration/tidb/biz/";
    private static final String CURRENT_SCRIPT = DIR + "V180__disclosure_granularity.sql";
    private static final String VERSION_SCRIPT = DIR + "V181__disclosure_granularity_version.sql";
    private static final String SEED_SCRIPT = DIR + "V182__disclosure_granularity_seed.sql";
    /** V0.14：整周期的起步值所有大类都改成旬。起步值是这两个脚本先后执行的结果。 */
    private static final String SEED_V014_SCRIPT = DIR + "V190__disclosure_granularity_whole_period_ten_day.sql";

    private DisclosureItDb() {
    }

    /**
     * 一套临时表。
     *
     * @param current 披露粒度的现行表
     * @param version 披露粒度的版本表
     * @param params  参数中心的三张表
     */
    public record Tables(String current, String version, ParamsItDb.Tables params) {

        public JdbcDisclosureGranularityStore store(JdbcTemplate jdbc) {
            return new JdbcDisclosureGranularityStore(jdbc, current, version);
        }

        /** 照起步值的迁移脚本（V182，再加 V190）把两张表填上（九个大类各一行）。 */
        public void seed() {
            JdbcTemplate admin = ParamsItDb.admin();
            for (String script : List.of(SEED_SCRIPT, SEED_V014_SCRIPT)) {
                for (String statement : read(script).split(";")) {
                    if (statement.isBlank()) {
                        continue;
                    }
                    admin.execute(rewrite(script, statement, current, version));
                }
            }
        }

        /** 只执行改起步值的那个脚本（V190），用来看它对已经生效过变更的大类怎么处理。 */
        public void applyWholePeriodTenDay() {
            JdbcTemplate admin = ParamsItDb.admin();
            for (String statement : read(SEED_V014_SCRIPT).split(";")) {
                if (!statement.isBlank()) {
                    admin.execute(rewrite(SEED_V014_SCRIPT, statement, current, version));
                }
            }
        }

        public void truncate() {
            JdbcTemplate admin = ParamsItDb.admin();
            for (String table : List.of(current, version)) {
                admin.execute("TRUNCATE TABLE " + SdpTestEnv.requireItName(table));
            }
            params.truncate();
        }

        public void drop() {
            JdbcTemplate admin = ParamsItDb.admin();
            for (String table : List.of(current, version)) {
                admin.execute("DROP TABLE IF EXISTS " + SdpTestEnv.requireItName(table));
            }
            params.drop();
        }
    }

    /** 建一套临时表，名字以 it_dsc_ 加上 name 开头；已经有就先删掉。 */
    public static Tables create(String name) {
        String prefix = SdpTestEnv.requireItName("it_dsc_" + name);
        Tables tables = new Tables(prefix + "_granularity", prefix + "_granularity_version",
                new ParamsItDb.Tables(prefix + "_change", prefix + "_effective", prefix + "_rule"));
        createLike(CURRENT_SCRIPT, "disclosure_granularity", tables.current());
        createLike(VERSION_SCRIPT, "disclosure_granularity_version", tables.version());
        createLike(DIR + "V30__param_change.sql", "param_change", tables.params().change());
        alterLike(DIR + "V60__param_change_notice.sql", "param_change", tables.params().change());
        alterLike(DIR + "V61__param_change_notice_index.sql", "param_change", tables.params().change());
        alterLike(DIR + "V240__param_change_pair.sql", "param_change", tables.params().change());
        alterLike(DIR + "V241__param_change_pair_index.sql", "param_change", tables.params().change());
        alterLike(DIR + "V270__param_change_rework_columns.sql", "param_change", tables.params().change());
        alterLike(DIR + "V271__param_change_no_holder_index.sql", "param_change", tables.params().change());
        alterLike(DIR + "V272__param_change_no_single_drop.sql", "param_change", tables.params().change());
        createLike(DIR + "V31__param_effective.sql", "param_effective", tables.params().effective());
        createLike(DIR + "V32__param_rule_effective.sql", "param_rule_effective", tables.params().rule());
        return tables;
    }

    /** 把起步值脚本里一条语句的两个表名换成临时表的名字；一个表名都没换到的语句不认。 */
    static String rewrite(String script, String statement, String current, String version) {
        String rewritten = statement
                .replaceAll("\\bdisclosure_granularity_version\\b", version)
                .replaceAll("\\bdisclosure_granularity\\b", current);
        if (rewritten.equals(statement)) {
            throw new IllegalStateException(script + " 里有认不出来的语句");
        }
        return rewritten;
    }

    private static String read(String script) {
        try {
            return Files.readString(ENV.repoRoot().resolve(script), StandardCharsets.UTF_8)
                    .replaceAll("(?m)^\\s*--.*$", "").trim().replaceAll(";$", "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void createLike(String script, String table, String itTable) {
        SdpTestEnv.requireItName(itTable);
        String ddl = read(script);
        String head = "CREATE TABLE " + table + " (";
        if (!ddl.contains(head) || ddl.contains(";")) {
            throw new IllegalStateException(script + " 应当只有一条 CREATE TABLE " + table + " 的语句");
        }
        JdbcTemplate admin = ParamsItDb.admin();
        admin.execute("DROP TABLE IF EXISTS " + itTable);
        admin.execute(ddl.replace(head, "CREATE TABLE " + itTable + " ("));
    }

    private static void alterLike(String script, String table, String itTable) {
        SdpTestEnv.requireItName(itTable);
        String ddl = read(script);
        String head = "ALTER TABLE " + table + "\n";
        if (!ddl.startsWith(head) || ddl.contains(";")) {
            throw new IllegalStateException(script + " 应当只有一条 ALTER TABLE " + table + " 的语句");
        }
        ParamsItDb.admin().execute("ALTER TABLE " + itTable + "\n" + ddl.substring(head.length()));
    }
}
