package com.sdp.access.price;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessItDb;
import com.sdp.access.RepoFiles;
import com.sdp.access.price.persistence.biz.JdbcPricePurgeStore;
import com.sdp.access.price.persistence.biz.JdbcPriceUploadStore;
import com.sdp.access.rule.persistence.biz.JdbcUploadRuleStore;
import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.env.SdpTestEnv;
import com.zaxxer.hikari.HikariDataSource;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 价格上传的集成测试用的业务库辅助：照正式的迁移脚本建 it_prc_ 开头的临时表（设置表、变更记录表、清除请求表，
 * 外加一张上传条件规则版本表——核对“规则过滤在前、字段丢弃在后”要用），用完删掉。
 * 被测的读写用业务后台服务的真实账号（它对业务库有库级读写权限，临时表也读写得了），连接参数和应用里的一样（时间按东八区）。
 * 临时表由迁移账号建和删。下游业务服务、网关账号的表级授权另有 PriceUploadGrantsIT 在正式表上核对。
 */
public final class PriceItDb implements AutoCloseable {

    /** 表名和它的迁移脚本。 */
    private static final Map<String, String> SCRIPTS = new LinkedHashMap<>();

    static {
        SCRIPTS.put(JdbcPriceUploadStore.DEFAULT_SETTING, "V260__price_upload_setting.sql");
        SCRIPTS.put(JdbcPriceUploadStore.DEFAULT_CHANGELOG, "V261__price_upload_change_log.sql");
        SCRIPTS.put(JdbcPricePurgeStore.DEFAULT_TABLE, "V262__price_purge_request.sql");
        SCRIPTS.put(JdbcUploadRuleStore.DEFAULT_TABLE, "V250__upload_rule_version.sql");
    }

    private final String prefix;
    private final HikariDataSource adminDataSource;
    private final HikariDataSource appDataSource;
    private final JdbcTemplate admin;
    private final JdbcTemplate app;
    private final TransactionTemplate appTransaction;

    private PriceItDb(String prefix) {
        AccessItDb.ENV.requireUp();
        if (!prefix.matches("it_prc_[a-z0-9]+_")) {
            throw new IllegalArgumentException("临时表的前缀要是 it_prc_某某_ 的样子：" + prefix);
        }
        this.prefix = prefix;
        this.adminDataSource = AccessItDb.dataSource(AccessItDb.ENV.tidbAdminAccount(), 2);
        this.appDataSource = AccessItDb.dataSource(SdpApp.BIZ_API.transactionalAccount(), 12);
        this.admin = new JdbcTemplate(adminDataSource);
        this.app = new JdbcTemplate(appDataSource);
        this.appTransaction = new TransactionTemplate(new DataSourceTransactionManager(appDataSource));
    }

    /** 建一套临时表。prefix 例如 it_prc_svc_。 */
    public static PriceItDb create(String prefix) {
        PriceItDb db = new PriceItDb(prefix);
        SCRIPTS.forEach((table, script) -> {
            String ddl = RepoFiles.read("deploy/migration/tidb/biz/" + script).replaceAll("(?m)^\\s*--.*$", "").trim()
                    .replaceAll(";$", "");
            String head = "CREATE TABLE " + table + " (";
            assertThat(ddl).as(script + " 应当只有一条建表语句").startsWith(head).doesNotContain(";");
            db.admin.execute("DROP TABLE IF EXISTS " + db.name(table));
            db.admin.execute(ddl.replace(head, "CREATE TABLE " + db.name(table) + " ("));
        });
        return db;
    }

    private String name(String table) {
        return SdpTestEnv.requireItName(prefix + table);
    }

    public String settingTable() {
        return name(JdbcPriceUploadStore.DEFAULT_SETTING);
    }

    public String changeTable() {
        return name(JdbcPriceUploadStore.DEFAULT_CHANGELOG);
    }

    public String purgeTable() {
        return name(JdbcPricePurgeStore.DEFAULT_TABLE);
    }

    public String ruleTable() {
        return name(JdbcUploadRuleStore.DEFAULT_TABLE);
    }

    public JdbcPriceUploadStore uploadStore() {
        return new JdbcPriceUploadStore(app, settingTable(), changeTable());
    }

    public JdbcPricePurgeStore purgeStore() {
        return new JdbcPricePurgeStore(app, purgeTable());
    }

    public JdbcUploadRuleStore ruleStore() {
        return new JdbcUploadRuleStore(app, ruleTable());
    }

    /** 迁移账号。只用来建表、删表、读回来核对、摆出测试要的局面。 */
    public JdbcTemplate admin() {
        return admin;
    }

    /** 业务后台服务的账号。被测的代码用它。 */
    public JdbcTemplate app() {
        return app;
    }

    public TransactionTemplate appTransaction() {
        return appTransaction;
    }

    public void truncate() {
        SCRIPTS.keySet().forEach(table -> admin.execute("TRUNCATE TABLE " + name(table)));
    }

    /** 删掉临时表、关掉连接。 */
    @Override
    public void close() {
        try {
            SCRIPTS.keySet().forEach(table -> admin.execute("DROP TABLE IF EXISTS " + name(table)));
        } finally {
            appDataSource.close();
            adminDataSource.close();
        }
    }
}
