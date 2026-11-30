package com.sdp.access;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.persistence.biz.AccessTables;
import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.testsupport.env.SdpTestEnv;
import com.zaxxer.hikari.HikariDataSource;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 集成测试用的业务库辅助：照正式的迁移脚本建 it_acc_ 开头的临时表，用完删掉。
 * 被测的读写用业务后台服务的真实账号（它对业务库有库级读写权限，临时表也读写得了），连接参数和应用里的一样（时间按东八区）。
 * 临时表由迁移账号建和删。下游业务服务账号的表级授权另有 AccessGrantsIT 在正式表上核对。
 */
public final class AccessItDb implements AutoCloseable {

    public static final SdpTestEnv ENV = SdpTestEnv.get();

    /** 表名和它的迁移脚本。 */
    private static final Map<String, String> SCRIPTS = new LinkedHashMap<>();

    static {
        SCRIPTS.put("access_app", "V170__access_app.sql");
        SCRIPTS.put("access_app_secret", "V171__access_app_secret.sql");
        SCRIPTS.put("access_call_log", "V172__access_call_log.sql");
    }

    private final String prefix;
    private final AccessTables tables;
    private final HikariDataSource adminDataSource;
    private final HikariDataSource appDataSource;
    private final JdbcTemplate admin;
    private final JdbcTemplate app;
    private final TransactionTemplate appTransaction;

    private AccessItDb(String prefix) {
        ENV.requireUp();
        if (!prefix.matches("it_acc_[a-z0-9]+_")) {
            throw new IllegalArgumentException("临时表的前缀要是 it_acc_某某_ 的样子：" + prefix);
        }
        this.prefix = prefix;
        this.tables = AccessTables.withPrefix(prefix);
        this.adminDataSource = dataSource(ENV.tidbAdminAccount(), 2);
        this.appDataSource = dataSource(SdpApp.BIZ_API.transactionalAccount(), 12);
        this.admin = new JdbcTemplate(adminDataSource);
        this.app = new JdbcTemplate(appDataSource);
        this.appTransaction = new TransactionTemplate(new DataSourceTransactionManager(appDataSource));
    }

    /** 建一套三张临时表。prefix 例如 it_acc_svc_。 */
    public static AccessItDb create(String prefix) {
        AccessItDb db = new AccessItDb(prefix);
        SCRIPTS.forEach((table, script) -> {
            String ddl = RepoFiles.read("deploy/migration/tidb/biz/" + script).replaceAll("(?m)^\\s*--.*$", "").trim()
                    .replaceAll(";$", "");
            String head = "CREATE TABLE " + table + " (";
            assertThat(ddl).as(script + " 应当只有一条建表语句").startsWith(head).doesNotContain(";");
            String itTable = SdpTestEnv.requireItName(prefix + table);
            db.admin.execute("DROP TABLE IF EXISTS " + itTable);
            db.admin.execute(ddl.replace(head, "CREATE TABLE " + itTable + " ("));
        });
        return db;
    }

    public AccessTables tables() {
        return tables;
    }

    /** 迁移账号。只用来建表、删表、读回来核对。 */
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

    /** 清空三张临时表。 */
    public void truncate() {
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

    /** 用任意账号连业务库（核对表级授权用）。用完要关。 */
    public static HikariDataSource dataSource(String account, int poolSize) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(ENV.tidbUrl(SdpDatabase.BIZ));
        dataSource.setUsername(account);
        dataSource.setPassword(ENV.tidbPassword(account));
        dataSource.setMaximumPoolSize(poolSize);
        dataSource.setMinimumIdle(0);
        dataSource.setPoolName("it-acc-" + account);
        dataSource.addDataSourceProperty("characterEncoding", "UTF-8");
        dataSource.addDataSourceProperty("connectionTimeZone", "Asia/Shanghai");
        dataSource.addDataSourceProperty("forceConnectionTimeZoneToSession", "true");
        dataSource.addDataSourceProperty("useServerPrepStmts", "true");
        dataSource.addDataSourceProperty("cachePrepStmts", "true");
        return dataSource;
    }
}
