package com.sdp.enterprise.qualification;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpApp;
import com.sdp.enterprise.EnterpriseItDb;
import com.sdp.enterprise.RepoFiles;
import com.sdp.enterprise.persistence.biz.EnterpriseTables;
import com.sdp.enterprise.qualification.persistence.biz.QualificationTables;
import com.sdp.testsupport.env.SdpTestEnv;
import com.zaxxer.hikari.HikariDataSource;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 资格认证的集成测试用的业务库辅助：照正式的迁移脚本建一套 it_qual_ 或 it_cls_ 开头的临时表（资格认证的九张，
 * 加上复核通过时要写的企业档案、购买主体这三张），用完删掉。被测的读写用应用的真实账号，临时表由迁移账号建和删。
 */
public final class QualificationItDb implements AutoCloseable {

    /** 表名和它的迁移脚本：前三张是企业档案的，后九张是资格认证的。 */
    private static final Map<String, String> SCRIPTS = new LinkedHashMap<>();

    private static final String SEED_SCRIPT = "V139__qualification_material_item_seed.sql";

    static {
        SCRIPTS.put("enterprise", "V50__enterprise.sql");
        SCRIPTS.put("buyer", "V53__buyer.sql");
        SCRIPTS.put("buyer_member", "V54__buyer_member.sql");
        SCRIPTS.put("mill_qualification", "V130__mill_qualification.sql");
        SCRIPTS.put("qualification_application", "V131__qualification_application.sql");
        SCRIPTS.put("qualification_application_category", "V132__qualification_application_category.sql");
        SCRIPTS.put("qualification_application_brand", "V133__qualification_application_brand.sql");
        SCRIPTS.put("qualification_material", "V134__qualification_material.sql");
        SCRIPTS.put("qualification_application_material", "V135__qualification_application_material.sql");
        SCRIPTS.put("qualification_category", "V136__qualification_category.sql");
        SCRIPTS.put("qualification_review", "V137__qualification_review.sql");
        SCRIPTS.put("qualification_material_item", "V138__qualification_material_item.sql");
    }

    private final String prefix;
    private final QualificationTables tables;
    private final EnterpriseTables enterpriseTables;
    private final HikariDataSource adminDataSource;
    private final HikariDataSource appDataSource;
    private final JdbcTemplate admin;
    private final JdbcTemplate app;
    private final TransactionTemplate appTransaction;

    private QualificationItDb(String prefix, SdpApp application) {
        EnterpriseItDb.ENV.requireUp();
        if (!prefix.matches("it_(qual|cls)_[a-z0-9]+_")) {
            throw new IllegalArgumentException("临时表的前缀要是 it_qual_某某_ 或 it_cls_某某_ 的样子：" + prefix);
        }
        this.prefix = prefix;
        this.tables = QualificationTables.withPrefix(prefix);
        this.enterpriseTables = EnterpriseTables.withPrefix(prefix);
        this.adminDataSource = EnterpriseItDb.dataSource(EnterpriseItDb.ENV.tidbAdminAccount(), 2);
        this.appDataSource = EnterpriseItDb.dataSource(application.transactionalAccount(), 12);
        this.admin = new JdbcTemplate(adminDataSource);
        this.app = new JdbcTemplate(appDataSource);
        this.appTransaction = new TransactionTemplate(new DataSourceTransactionManager(appDataSource));
    }

    /** 建一套十二张临时表，被测的代码用业务后台服务的账号。prefix 例如 it_qual_svc_。 */
    public static QualificationItDb create(String prefix) {
        QualificationItDb db = new QualificationItDb(prefix, SdpApp.BIZ_API);
        SCRIPTS.forEach((table, script) -> {
            String ddl = statement(script);
            String head = "CREATE TABLE " + table + " (";
            assertThat(ddl).as(script + " 应当只有一条建表语句").startsWith(head).doesNotContain(";");
            String itTable = SdpTestEnv.requireItName(prefix + table);
            db.admin.execute("DROP TABLE IF EXISTS " + itTable);
            db.admin.execute(ddl.replace(head, "CREATE TABLE " + itTable + " ("));
        });
        return db;
    }

    /** 把材料清单的初始内容（V139）放进临时表。 */
    public void seedItems() {
        String insert = statement(SEED_SCRIPT);
        String head = "INSERT INTO qualification_material_item";
        assertThat(insert).as(SEED_SCRIPT + " 应当只有一条插入语句").startsWith(head).doesNotContain(";");
        admin.execute(insert.replace(head, "INSERT INTO " + SdpTestEnv.requireItName(tables.item())));
    }

    private static String statement(String script) {
        return RepoFiles.read("deploy/migration/tidb/biz/" + script).replaceAll("(?m)^\\s*--.*$", "").trim()
                .replaceAll(";$", "");
    }

    public QualificationTables tables() {
        return tables;
    }

    public EnterpriseTables enterpriseTables() {
        return enterpriseTables;
    }

    /** 迁移账号。只用来建表、删表、造数据、读回来核对。 */
    public JdbcTemplate admin() {
        return admin;
    }

    /** 应用的账号。被测的代码用它。 */
    public JdbcTemplate app() {
        return app;
    }

    public TransactionTemplate appTransaction() {
        return appTransaction;
    }

    /** 清空十二张临时表。 */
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
