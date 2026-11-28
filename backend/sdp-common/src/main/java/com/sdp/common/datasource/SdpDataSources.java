package com.sdp.common.datasource;

import com.sdp.common.app.SdpDatabase;

/**
 * 交易库各数据源的 Bean 名字。每个库一套：连接池、事务管理器、事务模板、JdbcTemplate、MyBatis 的会话工厂。
 *
 * <p>一个应用有多个库，没有“默认的”那一个，所以注入和声明事务时都要写明是哪个库：
 * <pre>
 * &#64;Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate jdbc
 * &#64;Transactional(SdpDataSources.DETAIL_TX)
 * </pre>
 * 这些 Bean 只在配置了 sdp.datasource.库名.url 时才有。
 */
public final class SdpDataSources {

    public static final String BIZ_DATA_SOURCE = "bizDataSource";
    public static final String AUDIT_DATA_SOURCE = "auditDataSource";
    public static final String DETAIL_DATA_SOURCE = "detailDataSource";
    public static final String POOL_DATA_SOURCE = "poolDataSource";

    public static final String BIZ_TX = "bizTransactionManager";
    public static final String AUDIT_TX = "auditTransactionManager";
    public static final String DETAIL_TX = "detailTransactionManager";
    public static final String POOL_TX = "poolTransactionManager";

    public static final String BIZ_TX_TEMPLATE = "bizTransactionTemplate";
    public static final String AUDIT_TX_TEMPLATE = "auditTransactionTemplate";
    public static final String DETAIL_TX_TEMPLATE = "detailTransactionTemplate";
    public static final String POOL_TX_TEMPLATE = "poolTransactionTemplate";

    public static final String BIZ_JDBC = "bizJdbcTemplate";
    public static final String AUDIT_JDBC = "auditJdbcTemplate";
    public static final String DETAIL_JDBC = "detailJdbcTemplate";
    public static final String POOL_JDBC = "poolJdbcTemplate";

    public static final String BIZ_NAMED_JDBC = "bizNamedJdbcTemplate";
    public static final String AUDIT_NAMED_JDBC = "auditNamedJdbcTemplate";
    public static final String DETAIL_NAMED_JDBC = "detailNamedJdbcTemplate";
    public static final String POOL_NAMED_JDBC = "poolNamedJdbcTemplate";

    public static final String BIZ_SQL_SESSION_FACTORY = "bizSqlSessionFactory";
    public static final String AUDIT_SQL_SESSION_FACTORY = "auditSqlSessionFactory";
    public static final String DETAIL_SQL_SESSION_FACTORY = "detailSqlSessionFactory";
    public static final String POOL_SQL_SESSION_FACTORY = "poolSqlSessionFactory";

    /** 配置项的前缀：sdp.datasource.库名.url 等。 */
    public static final String PROPERTY_PREFIX = "sdp.datasource";

    private SdpDataSources() {
    }

    public static String dataSource(SdpDatabase database) {
        return database.segment() + "DataSource";
    }

    public static String transactionManager(SdpDatabase database) {
        return database.segment() + "TransactionManager";
    }

    public static String transactionTemplate(SdpDatabase database) {
        return database.segment() + "TransactionTemplate";
    }

    public static String jdbcTemplate(SdpDatabase database) {
        return database.segment() + "JdbcTemplate";
    }

    public static String namedJdbcTemplate(SdpDatabase database) {
        return database.segment() + "NamedJdbcTemplate";
    }

    public static String sqlSessionFactory(SdpDatabase database) {
        return database.segment() + "SqlSessionFactory";
    }

    public static String sqlSessionTemplate(SdpDatabase database) {
        return database.segment() + "SqlSessionTemplate";
    }

    public static String mapperScanner(SdpDatabase database) {
        return database.segment() + "MapperScanner";
    }

    /** Mapper 接口所在的包：任何模块里的 persistence.库名 包。 */
    public static String mapperPackage(SdpDatabase database) {
        return "com.sdp.**.persistence." + database.segment();
    }

    /** Mapper 的 XML 文件放在 resources 的 mapper/库名/ 下。 */
    public static String mapperLocations(SdpDatabase database) {
        return "classpath*:mapper/" + database.segment() + "/**/*.xml";
    }
}
