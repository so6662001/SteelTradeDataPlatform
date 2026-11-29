package com.sdp.enterprise;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.enterprise.persistence.biz.EnterpriseTables;
import com.sdp.testsupport.env.SdpTestEnv;
import com.zaxxer.hikari.HikariDataSource;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 集成测试用的业务库辅助：照正式的迁移脚本建 it_ent_ 开头的临时表，用完删掉；
 * 被测的读写用业务后台服务的真实账号，连接参数和应用里的一样（时间按东八区）。
 * 临时表由迁移账号建和删。
 */
public final class EnterpriseItDb implements AutoCloseable {

    public static final SdpTestEnv ENV = SdpTestEnv.get();

    /** 表名和它的迁移脚本。 */
    private static final Map<String, String> SCRIPTS = new LinkedHashMap<>();

    static {
        SCRIPTS.put("enterprise", "V50__enterprise.sql");
        SCRIPTS.put("enterprise_downstream_status", "V51__enterprise_downstream_status.sql");
        SCRIPTS.put("enterprise_status_event", "V52__enterprise_status_event.sql");
        SCRIPTS.put("buyer", "V53__buyer.sql");
        SCRIPTS.put("buyer_member", "V54__buyer_member.sql");
    }

    private final String prefix;
    private final EnterpriseTables tables;
    private final HikariDataSource adminDataSource;
    private final HikariDataSource appDataSource;
    private final JdbcTemplate admin;
    private final JdbcTemplate app;
    private final TransactionTemplate appTransaction;

    private EnterpriseItDb(String prefix) {
        ENV.requireUp();
        if (!prefix.matches("it_ent_[a-z0-9]+_")) {
            throw new IllegalArgumentException("临时表的前缀要是 it_ent_某某_ 的样子：" + prefix);
        }
        this.prefix = prefix;
        this.tables = EnterpriseTables.withPrefix(prefix);
        this.adminDataSource = dataSource(ENV.tidbAdminAccount(), 2);
        this.appDataSource = dataSource(SdpApp.BIZ_API.transactionalAccount(), 12);
        this.admin = new JdbcTemplate(adminDataSource);
        this.app = new JdbcTemplate(appDataSource);
        this.appTransaction = new TransactionTemplate(new DataSourceTransactionManager(appDataSource));
    }

    /** 建一套五张临时表。prefix 例如 it_ent_svc_。 */
    public static EnterpriseItDb create(String prefix) {
        EnterpriseItDb db = new EnterpriseItDb(prefix);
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

    public EnterpriseTables tables() {
        return tables;
    }

    /** 迁移账号。只用来建表、删表、造大量数据、读回来核对。 */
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

    /** 清空五张临时表。 */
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
        dataSource.setPoolName("it-ent-" + account);
        dataSource.addDataSourceProperty("characterEncoding", "UTF-8");
        dataSource.addDataSourceProperty("connectionTimeZone", "Asia/Shanghai");
        dataSource.addDataSourceProperty("forceConnectionTimeZoneToSession", "true");
        dataSource.addDataSourceProperty("useServerPrepStmts", "true");
        dataSource.addDataSourceProperty("cachePrepStmts", "true");
        return dataSource;
    }
}
