package com.sdp.testsupport.it;

import com.sdp.common.app.SdpDatabase;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Properties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * 集成测试里连测试环境的交易库：准备和清理 it_ 开头的临时表用迁移账号，被测的代码用应用自己的账号。
 */
public final class ItDb {

    private static final SdpTestEnv ENV = SdpTestEnv.get();

    private ItDb() {
    }

    /** 迁移账号的连接，只用来建、删测试用的临时表。 */
    public static JdbcTemplate admin(SdpDatabase database) {
        return as(ENV.tidbAdminAccount(), database);
    }

    /** 用某个账号连某个库。每次用完就关，不留连接池。 */
    public static JdbcTemplate as(String account, SdpDatabase database) {
        ENV.requireUp();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(ENV.tidbUrl(database), account,
                ENV.tidbPassword(account));
        Properties properties = new Properties();
        properties.setProperty("connectTimeout", "5000");
        properties.setProperty("socketTimeout", "60000");
        properties.setProperty("characterEncoding", "UTF-8");
        properties.setProperty("connectionTimeZone", "Asia/Shanghai");
        properties.setProperty("forceConnectionTimeZoneToSession", "true");
        dataSource.setConnectionProperties(properties);
        return new JdbcTemplate(dataSource);
    }

    public static void drop(SdpDatabase database, String... tables) {
        JdbcTemplate admin = admin(database);
        for (String table : tables) {
            admin.execute("DROP TABLE IF EXISTS `" + SdpTestEnv.requireItName(table) + "`");
        }
    }

    /**
     * 照着正式的迁移脚本建一张临时表：读脚本里的建表语句，把表名换成 it_ 开头的。
     * 这样测试用的表结构永远和正式的一样。
     *
     * @param migration 脚本相对 deploy/migration/tidb 的路径，例如 biz/V1__sys_worker_lease.sql
     */
    public static void createLike(SdpDatabase database, String migration, String table, String itTable) {
        SdpTestEnv.requireItName(itTable);
        String sql;
        try {
            sql = Files.readString(ENV.repoRoot().resolve("deploy/migration/tidb").resolve(migration),
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("读不了迁移脚本 " + migration, e);
        }
        String ddl = sql.replaceAll("(?m)^--.*$", "").trim();
        if (ddl.endsWith(";")) {
            ddl = ddl.substring(0, ddl.length() - 1);
        }
        if (!ddl.contains("CREATE TABLE " + table + " ") || ddl.contains(";")) {
            throw new IllegalStateException(migration + " 不是只有一条 CREATE TABLE " + table + " 的脚本");
        }
        drop(database, itTable);
        admin(database).execute(ddl.replace("CREATE TABLE " + table + " ", "CREATE TABLE " + itTable + " "));
    }
}
