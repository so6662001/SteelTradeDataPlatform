package com.sdp.enterprise.listing;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpApp;
import com.sdp.enterprise.EnterpriseItDb;
import com.sdp.enterprise.RepoFiles;
import com.sdp.enterprise.admission.persistence.biz.AdmissionTables;
import com.sdp.enterprise.listing.persistence.biz.ListingTables;
import com.sdp.enterprise.persistence.biz.EnterpriseTables;
import com.sdp.testsupport.env.SdpTestEnv;
import com.zaxxer.hikari.HikariDataSource;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 上架的集成测试用的业务库辅助：照正式的迁移脚本建一套 it_lst_ 开头的临时表（上架的八张，加上它要读的
 * 企业档案、板块状态、购买主体、集团归并关系、准入申请、准入申报的大类这六张），用完删掉。
 * 被测的读写用业务后台服务的真实账号，临时表由迁移账号建和删。
 */
public final class ListingItDb implements AutoCloseable {

    /** 表名和它的迁移脚本：前六张是别的任务的表，后八张是上架的。 */
    private static final Map<String, String> SCRIPTS = new LinkedHashMap<>();

    static {
        SCRIPTS.put("enterprise", "V50__enterprise.sql");
        SCRIPTS.put("enterprise_downstream_status", "V51__enterprise_downstream_status.sql");
        SCRIPTS.put("buyer", "V53__buyer.sql");
        SCRIPTS.put("buyer_member", "V54__buyer_member.sql");
        SCRIPTS.put("downstream_admission", "V80__downstream_admission.sql");
        SCRIPTS.put("downstream_admission_category", "V81__downstream_admission_category.sql");
        SCRIPTS.put("listing", "V140__listing.sql");
        SCRIPTS.put("listing_target", "V141__listing_target.sql");
        SCRIPTS.put("listing_anonymous_code", "V142__listing_anonymous_code.sql");
        SCRIPTS.put("listing_profile_version", "V143__listing_profile_version.sql");
        SCRIPTS.put("listing_category_declaration", "V144__listing_category_declaration.sql");
        SCRIPTS.put("listing_change_log", "V145__listing_change_log.sql");
        SCRIPTS.put("listing_declaration_check", "V146__listing_declaration_check.sql");
        SCRIPTS.put("listing_scale_band", "V147__listing_scale_band.sql");
    }

    private final String prefix;
    private final ListingTables tables;
    private final AdmissionTables admissionTables;
    private final EnterpriseTables enterpriseTables;
    private final HikariDataSource adminDataSource;
    private final HikariDataSource appDataSource;
    private final JdbcTemplate admin;
    private final JdbcTemplate app;
    private final TransactionTemplate appTransaction;

    private ListingItDb(String prefix) {
        EnterpriseItDb.ENV.requireUp();
        if (!prefix.matches("it_(lst|cls)_[a-z0-9]+_")) {
            throw new IllegalArgumentException("临时表的前缀要是 it_lst_某某_ 或 it_cls_某某_ 的样子：" + prefix);
        }
        this.prefix = prefix;
        this.tables = ListingTables.withPrefix(prefix);
        this.admissionTables = AdmissionTables.withPrefix(prefix);
        this.enterpriseTables = EnterpriseTables.withPrefix(prefix);
        this.adminDataSource = EnterpriseItDb.dataSource(EnterpriseItDb.ENV.tidbAdminAccount(), 2);
        this.appDataSource = EnterpriseItDb.dataSource(SdpApp.BIZ_API.transactionalAccount(), 12);
        this.admin = new JdbcTemplate(adminDataSource);
        this.app = new JdbcTemplate(appDataSource);
        this.appTransaction = new TransactionTemplate(new DataSourceTransactionManager(appDataSource));
    }

    /** 建一套十四张临时表。prefix 例如 it_lst_svc_。 */
    public static ListingItDb create(String prefix) {
        ListingItDb db = new ListingItDb(prefix);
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

    public ListingTables tables() {
        return tables;
    }

    public AdmissionTables admissionTables() {
        return admissionTables;
    }

    public EnterpriseTables enterpriseTables() {
        return enterpriseTables;
    }

    /** 一张临时表的全名。 */
    public String table(String name) {
        return SdpTestEnv.requireItName(prefix + name);
    }

    /** 迁移账号。只用来建表、删表、造数据、读回来核对。 */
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

    /** 清空十四张临时表。 */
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
