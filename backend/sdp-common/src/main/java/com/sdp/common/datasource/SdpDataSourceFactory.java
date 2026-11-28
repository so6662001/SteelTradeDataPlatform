package com.sdp.common.datasource;

import com.sdp.common.app.SdpDatabase;
import com.zaxxer.hikari.HikariDataSource;

/**
 * 按配置创建连接池。两套数据库都走 MySQL 协议，驱动是 MySQL Connector/J。
 *
 * <p>连接池在第一次取连接时才真正去连数据库，所以数据库暂时连不上时应用也能起来，
 * 由健康检查报告“不健康”，恢复以后自动恢复。
 */
public final class SdpDataSourceFactory {

    private static final String DRIVER = "com.mysql.cj.jdbc.Driver";

    private SdpDataSourceFactory() {
    }

    public static HikariDataSource create(SdpDatabase database, SdpDataSourceSettings settings) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setPoolName("sdp-" + database.segment());
        dataSource.setDriverClassName(DRIVER);
        dataSource.setJdbcUrl(settings.getUrl().trim());
        dataSource.setUsername(settings.getUsername());
        dataSource.setPassword(settings.getPassword());
        dataSource.setMaximumPoolSize(settings.getMaxPoolSize());
        dataSource.setMinimumIdle(Math.min(settings.getMinIdle(), settings.getMaxPoolSize()));
        dataSource.setConnectionTimeout(settings.getConnectionTimeout().toMillis());
        dataSource.setValidationTimeout(Math.min(3000, settings.getConnectionTimeout().toMillis()));
        dataSource.setMaxLifetime(30 * 60 * 1000L);
        dataSource.setKeepaliveTime(2 * 60 * 1000L);

        // 字符集和时区：时间一律按东八区，不靠服务器的默认设置（PRD 08 的时间口径）
        property(dataSource, settings, "characterEncoding", "UTF-8");
        property(dataSource, settings, "connectionTimeZone", "Asia/Shanghai");
        property(dataSource, settings, "forceConnectionTimeZoneToSession", "true");
        property(dataSource, settings, "connectTimeout", String.valueOf(settings.getConnectionTimeout().toMillis()));
        // 读不到数据的连接不要一直挂着：比语句超时多留一点余量
        property(dataSource, settings, "socketTimeout",
                String.valueOf(settings.getQueryTimeout().toMillis() + 10_000));
        if (database.inTransactionalDatabase()) {
            // TiDB 推荐的做法：服务端预编译并缓存
            property(dataSource, settings, "useServerPrepStmts", "true");
            property(dataSource, settings, "cachePrepStmts", "true");
            property(dataSource, settings, "prepStmtCacheSize", "250");
            property(dataSource, settings, "prepStmtCacheSqlLimit", "4096");
        } else {
            // StarRocks：用客户端预编译
            property(dataSource, settings, "useServerPrepStmts", "false");
        }
        return dataSource;
    }

    /** 地址里已经写了的参数以地址为准。 */
    private static void property(HikariDataSource dataSource, SdpDataSourceSettings settings, String name,
            String value) {
        String url = settings.getUrl();
        if (!url.contains("?" + name + "=") && !url.contains("&" + name + "=")) {
            dataSource.addDataSourceProperty(name, value);
        }
    }
}
