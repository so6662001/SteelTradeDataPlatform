package com.sdp.access.setting;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessApp;
import com.sdp.access.AccessAppStatus;
import com.sdp.access.AccessEnv;
import com.sdp.access.AccessItDb;
import com.sdp.access.RepoFiles;
import com.sdp.access.persistence.biz.AccessTables;
import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.setting.persistence.biz.JdbcSpecWritingStore;
import com.sdp.access.setting.persistence.biz.JdbcUploadGrainSwitchStore;
import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.env.SdpTestEnv;
import com.zaxxer.hikari.HikariDataSource;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 上传设置的集成测试用的业务库辅助：照正式的迁移脚本建 it_ups_ 开头的临时表（粒度切换表、规格写法声明表，和要读的应用表），用完删掉。
 * 被测的读写用业务后台服务的真实账号（它对业务库有库级读写权限，临时表也读写得了），连接参数和应用里的一样（时间按东八区）。
 * 临时表由迁移账号建和删。下游业务服务账号的表级授权另有 UploadSettingGrantsIT 在正式表上核对。
 */
public final class UploadSettingItDb implements AutoCloseable {

    /** 表名和它的迁移脚本。 */
    private static final Map<String, String> SCRIPTS = new LinkedHashMap<>();

    static {
        SCRIPTS.put(JdbcAccessAppStore.DEFAULT_APP, "V170__access_app.sql");
        SCRIPTS.put(JdbcUploadGrainSwitchStore.DEFAULT_TABLE, "V230__upload_grain_switch.sql");
        SCRIPTS.put(JdbcSpecWritingStore.DEFAULT_TABLE, "V231__spec_writing_declaration.sql");
    }

    private final String prefix;
    private final HikariDataSource adminDataSource;
    private final HikariDataSource appDataSource;
    private final JdbcTemplate admin;
    private final JdbcTemplate app;
    private final TransactionTemplate appTransaction;

    private UploadSettingItDb(String prefix) {
        AccessItDb.ENV.requireUp();
        if (!prefix.matches("it_ups_[a-z0-9]+_")) {
            throw new IllegalArgumentException("临时表的前缀要是 it_ups_某某_ 的样子：" + prefix);
        }
        this.prefix = prefix;
        this.adminDataSource = AccessItDb.dataSource(AccessItDb.ENV.tidbAdminAccount(), 2);
        this.appDataSource = AccessItDb.dataSource(SdpApp.BIZ_API.transactionalAccount(), 12);
        this.admin = new JdbcTemplate(adminDataSource);
        this.app = new JdbcTemplate(appDataSource);
        this.appTransaction = new TransactionTemplate(new DataSourceTransactionManager(appDataSource));
    }

    /** 建一套临时表。prefix 例如 it_ups_svc_。 */
    public static UploadSettingItDb create(String prefix) {
        UploadSettingItDb db = new UploadSettingItDb(prefix);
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

    /** 粒度切换的临时表的名字。 */
    public String switchTable() {
        return prefix + JdbcUploadGrainSwitchStore.DEFAULT_TABLE;
    }

    /** 应用的临时表的名字。 */
    public String appTable() {
        return prefix + JdbcAccessAppStore.DEFAULT_APP;
    }

    public JdbcUploadGrainSwitchStore switchStore() {
        return new JdbcUploadGrainSwitchStore(app, switchTable());
    }

    /** 规格写法声明的临时表的名字。 */
    public String specWritingTable() {
        return prefix + JdbcSpecWritingStore.DEFAULT_TABLE;
    }

    public JdbcSpecWritingStore specWritingStore() {
        return new JdbcSpecWritingStore(app, specWritingTable());
    }

    /** 读应用的临时表。密钥、调用日志两张表没有建，这个存取对象也用不到它们。 */
    public JdbcAccessAppStore appStore() {
        return new JdbcAccessAppStore(app, AccessTables.withPrefix(prefix));
    }

    /** 给一家企业在一个环境里登记一个来源系统（造一个应用）。应用的标识由调用方给，不能重复。 */
    public void registerSource(long appId, long enterpriseId, AccessEnv env, String sourceSystem, String name,
            LocalDateTime createdAt) {
        appStore().insert(new AccessApp(appId, enterpriseId, env, env.appKeyPrefix() + "ups" + appId, name + "上传",
                sourceSystem, name, AccessAppStatus.ENABLED, false, List.of(), null, null, 1, createdAt, createdAt),
                1L);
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

    /** 清空这一套临时表。 */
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
}
