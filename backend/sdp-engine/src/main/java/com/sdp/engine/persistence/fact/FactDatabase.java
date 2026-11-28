package com.sdp.engine.persistence.fact;

import com.sdp.common.app.SdpDatabase;
import com.sdp.common.datasource.SdpDataSourceFactory;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * 事实库的查询连接（MySQL 协议）。
 *
 * <p>故意不把连接池登记成 Spring 里的 DataSource：这样别的模块注入不到它，
 * 框架的就绪检查（看的是交易库）也不会因为分析库连不上而把整个应用判成不可用。
 * 分析库的连通性另有一项健康检查 fact。
 */
public final class FactDatabase implements AutoCloseable {

    private final HikariDataSource dataSource;
    private final JdbcTemplate jdbcTemplate;
    private final NamedParameterJdbcTemplate namedJdbcTemplate;

    public FactDatabase(FactSettings settings) {
        this.dataSource = SdpDataSourceFactory.create(SdpDatabase.FACT, settings);
        this.jdbcTemplate = new JdbcTemplate(dataSource);
        this.jdbcTemplate.setQueryTimeout((int) Math.max(1, settings.getQueryTimeout().toSeconds()));
        this.namedJdbcTemplate = new NamedParameterJdbcTemplate(jdbcTemplate);
    }

    public JdbcTemplate jdbc() {
        return jdbcTemplate;
    }

    public NamedParameterJdbcTemplate namedJdbc() {
        return namedJdbcTemplate;
    }

    /** 分析库能不能连上。连不上返回 false，不抛异常。 */
    public boolean isReachable() {
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
