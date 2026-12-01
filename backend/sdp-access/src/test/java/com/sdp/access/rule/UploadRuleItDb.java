package com.sdp.access.rule;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessItDb;
import com.sdp.access.RepoFiles;
import com.sdp.access.rule.persistence.biz.JdbcUploadRuleStore;
import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.env.SdpTestEnv;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 上传条件规则的集成测试用的业务库辅助：照正式的迁移脚本建 it_rul_ 开头的临时表（规则版本表），用完删掉。
 * 被测的读写用业务后台服务的真实账号（它对业务库有库级读写权限，临时表也读写得了），连接参数和应用里的一样（时间按东八区）。
 * 临时表由迁移账号建和删。下游业务服务、网关账号的表级授权另有 UploadRuleGrantsIT 在正式表上核对。
 */
public final class UploadRuleItDb implements AutoCloseable {

    private static final String SCRIPT = "V250__upload_rule_version.sql";

    private final String table;
    private final HikariDataSource adminDataSource;
    private final HikariDataSource appDataSource;
    private final JdbcTemplate admin;
    private final JdbcTemplate app;
    private final TransactionTemplate appTransaction;

    private UploadRuleItDb(String prefix) {
        AccessItDb.ENV.requireUp();
        if (!prefix.matches("it_rul_[a-z0-9]+_")) {
            throw new IllegalArgumentException("临时表的前缀要是 it_rul_某某_ 的样子：" + prefix);
        }
        this.table = SdpTestEnv.requireItName(prefix + JdbcUploadRuleStore.DEFAULT_TABLE);
        this.adminDataSource = AccessItDb.dataSource(AccessItDb.ENV.tidbAdminAccount(), 2);
        this.appDataSource = AccessItDb.dataSource(SdpApp.BIZ_API.transactionalAccount(), 12);
        this.admin = new JdbcTemplate(adminDataSource);
        this.app = new JdbcTemplate(appDataSource);
        this.appTransaction = new TransactionTemplate(new DataSourceTransactionManager(appDataSource));
    }

    /** 建临时表。prefix 例如 it_rul_svc_。 */
    public static UploadRuleItDb create(String prefix) {
        UploadRuleItDb db = new UploadRuleItDb(prefix);
        String ddl = RepoFiles.read("deploy/migration/tidb/biz/" + SCRIPT).replaceAll("(?m)^\\s*--.*$", "").trim()
                .replaceAll(";$", "");
        String head = "CREATE TABLE " + JdbcUploadRuleStore.DEFAULT_TABLE + " (";
        assertThat(ddl).as(SCRIPT + " 应当只有一条建表语句").startsWith(head).doesNotContain(";");
        db.admin.execute("DROP TABLE IF EXISTS " + db.table);
        db.admin.execute(ddl.replace(head, "CREATE TABLE " + db.table + " ("));
        return db;
    }

    /** 规则版本的临时表的名字。 */
    public String table() {
        return table;
    }

    public JdbcUploadRuleStore store() {
        return new JdbcUploadRuleStore(app, table);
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
        admin.execute("TRUNCATE TABLE " + table);
    }

    /** 删掉临时表、关掉连接。 */
    @Override
    public void close() {
        try {
            admin.execute("DROP TABLE IF EXISTS " + table);
        } finally {
            appDataSource.close();
            adminDataSource.close();
        }
    }
}
