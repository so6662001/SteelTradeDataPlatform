package com.sdp.params.disclosure.persistence.biz;

import com.sdp.common.app.SdpDatabase;
import com.sdp.params.ParamChangeStore;
import com.sdp.params.ParamEffectiveStore;
import com.sdp.params.disclosure.DisclosureGranularityStore;
import com.sdp.params.persistence.biz.DisclosureApiItParamStores;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * 业务后台的应用级测试用的临时表：照正式的迁移脚本建五张 it_dsc_ 开头的表（披露粒度的现行表、版本表，
 * 参数中心的变更单、平台参数、规则内容），让应用读写它们，不动正式的表（那里面是整个环境共用的现行配置）。
 *
 * <p>放在这个包里是因为存取类带表名的构造器只在包内可见（正式代码不能随便换表名）。
 */
public final class DisclosureApiItTables {

    private static final SdpTestEnv ENV = SdpTestEnv.get();
    private static final String DIR = "deploy/migration/tidb/biz/";
    private static final String SEED_SCRIPT = DIR + "V182__disclosure_granularity_seed.sql";
    /** V0.14：整周期的起步值所有大类都改成旬。起步值是这两个脚本先后执行的结果。 */
    private static final String SEED_V014_SCRIPT = DIR + "V190__disclosure_granularity_whole_period_ten_day.sql";
    /** T-M4-24、T-M4-25：品名以下可组合的地区改成全国，整周期等于旬的改成不单独设。起步值是这三个脚本先后执行的结果。 */
    private static final String SEED_NATIONAL_SCRIPT = DIR
            + "V282__disclosure_granularity_national_and_follow_default.sql";

    private final String current;
    private final String version;
    private final String change;
    private final String effective;
    private final String rule;

    /** @param name 这组表的名字，表名都以 it_dsc_ 加上它开头 */
    public DisclosureApiItTables(String name) {
        String prefix = SdpTestEnv.requireItName("it_dsc_" + name);
        this.current = prefix + "_granularity";
        this.version = prefix + "_granularity_version";
        this.change = prefix + "_change";
        this.effective = prefix + "_effective";
        this.rule = prefix + "_rule";
    }

    private List<String> all() {
        return List.of(current, version, change, effective, rule);
    }

    /** 用迁移账号建表；已经有就先删掉。 */
    public void create() {
        createLike(DIR + "V180__disclosure_granularity.sql", "disclosure_granularity", current);
        createLike(DIR + "V181__disclosure_granularity_version.sql", "disclosure_granularity_version", version);
        alterLike(DIR + "V280__disclosure_granularity_national_whole_period_optional.sql", "disclosure_granularity",
                current);
        alterLike(DIR + "V281__disclosure_granularity_version_national_whole_period_optional.sql",
                "disclosure_granularity_version", version);
        createLike(DIR + "V30__param_change.sql", "param_change", change);
        alterLike(DIR + "V60__param_change_notice.sql", "param_change", change);
        alterLike(DIR + "V61__param_change_notice_index.sql", "param_change", change);
        alterLike(DIR + "V240__param_change_pair.sql", "param_change", change);
        alterLike(DIR + "V241__param_change_pair_index.sql", "param_change", change);
        alterLike(DIR + "V270__param_change_rework_columns.sql", "param_change", change);
        alterLike(DIR + "V271__param_change_no_holder_index.sql", "param_change", change);
        alterLike(DIR + "V272__param_change_no_single_drop.sql", "param_change", change);
        alterLike(DIR + "V283__param_change_impact.sql", "param_change", change);
        createLike(DIR + "V31__param_effective.sql", "param_effective", effective);
        createLike(DIR + "V32__param_rule_effective.sql", "param_rule_effective", rule);
    }

    /** 清空五张表，再照起步值的迁移脚本（V182，再加 V190、V282）把披露粒度的两张表填上。 */
    public void reset() {
        JdbcTemplate admin = admin();
        all().forEach(table -> admin.execute("TRUNCATE TABLE " + table));
        for (String script : List.of(SEED_SCRIPT, SEED_V014_SCRIPT, SEED_NATIONAL_SCRIPT)) {
            for (String statement : read(script).split(";")) {
                if (statement.isBlank()) {
                    continue;
                }
                String rewritten = statement
                        .replaceAll("\\bdisclosure_granularity_version\\b", version)
                        .replaceAll("\\bdisclosure_granularity\\b", current);
                if (rewritten.equals(statement)) {
                    throw new IllegalStateException(script + " 里有认不出来的语句");
                }
                admin.execute(rewritten);
            }
        }
    }

    public void drop() {
        JdbcTemplate admin = admin();
        all().forEach(table -> admin.execute("DROP TABLE IF EXISTS " + table));
    }

    public DisclosureGranularityStore granularityStore(JdbcTemplate jdbc) {
        return new JdbcDisclosureGranularityStore(jdbc, current, version);
    }

    public ParamChangeStore changeStore(JdbcTemplate jdbc) {
        return DisclosureApiItParamStores.changeStore(jdbc, change);
    }

    public ParamEffectiveStore platformStore(JdbcTemplate jdbc) {
        return DisclosureApiItParamStores.effectiveStore(jdbc, effective);
    }

    public ParamEffectiveStore ruleStore(JdbcTemplate jdbc) {
        return DisclosureApiItParamStores.effectiveStore(jdbc, rule);
    }

    /**
     * 把一个大类在两张临时表里的品名以下可组合的地区直接改成 2026-12 以前的写法（省、地级市），
     * 用来看接口怎么读老数据。正式的表里这样的行在 V282 执行以后只会留在已经生效过变更的大类的历史版本里。
     */
    public void legacySubProductRegion(String categoryCode, String region) {
        JdbcTemplate admin = admin();
        for (String table : List.of(current, version)) {
            int rows = admin.update("UPDATE " + table + " SET sub_product_region = ? WHERE category_code = ?",
                    region, categoryCode);
            if (rows != 1) {
                throw new IllegalStateException(table + " 里 " + categoryCode + " 应当正好有一行");
            }
        }
    }

    /**
     * 把一个大类在现行表里单独设的整周期直接改掉，不经过变更。用来摆出“单独设的值比全平台默认值细”的一行：
     * 正常的流程留不下这样的行（默认值改粗的变更生效时它们随着变粗），只有默认值的变更和大类的变更在两个事务里
     * 前后脚生效时可能留下，接口和读取入口这时也不能给出更细的值。
     */
    public void ownWholePeriodBehindDefault(String categoryCode, String wholePeriod) {
        int rows = admin().update("UPDATE " + current + " SET whole_period = ? WHERE category_code = ?",
                wholePeriod, categoryCode);
        if (rows != 1) {
            throw new IllegalStateException(current + " 里 " + categoryCode + " 应当正好有一行");
        }
    }

    /** 披露粒度两张临时表各有多少行（迁移账号数）。 */
    public int[] granularityRows() {
        JdbcTemplate admin = admin();
        return new int[] {admin.queryForObject("SELECT COUNT(*) FROM " + current, Integer.class),
                admin.queryForObject("SELECT COUNT(*) FROM " + version, Integer.class)};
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
        String ddl = read(script);
        String head = "CREATE TABLE " + table + " (";
        if (!ddl.contains(head) || ddl.contains(";")) {
            throw new IllegalStateException(script + " 应当只有一条 CREATE TABLE " + table + " 的语句");
        }
        JdbcTemplate admin = admin();
        admin.execute("DROP TABLE IF EXISTS " + itTable);
        admin.execute(ddl.replace(head, "CREATE TABLE " + itTable + " ("));
    }

    private static void alterLike(String script, String table, String itTable) {
        String ddl = read(script);
        String head = "ALTER TABLE " + table + "\n";
        if (!ddl.startsWith(head) || ddl.contains(";")) {
            throw new IllegalStateException(script + " 应当只有一条 ALTER TABLE " + table + " 的语句");
        }
        admin().execute("ALTER TABLE " + itTable + "\n" + ddl.substring(head.length()));
    }

    private static JdbcTemplate admin() {
        ENV.requireUp();
        String account = ENV.tidbAdminAccount();
        return new JdbcTemplate(new DriverManagerDataSource(ENV.tidbUrl(SdpDatabase.BIZ), account,
                ENV.tidbPassword(account)));
    }
}
