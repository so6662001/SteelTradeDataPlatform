package com.sdp.datagen.persistence.biz;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.datasource.SdpDataSourceFactory;
import com.sdp.common.datasource.SdpDataSourceSettings;
import com.sdp.datagen.core.GenStore;
import com.sdp.datagen.core.ReferenceData;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 造数工具到业务库的连接。连接池由数据访问基座的工厂建，参数（字符集、东八区、预编译）和应用里的一样。
 *
 * <p>用的是业务后台服务的账号：企业、购买主体、标准仓库这些表本来就是业务后台负责写的，它对业务库有增删改查的权限。
 * 造数工具不建新账号、不加授权；它也不写审计库（审计库只能追加，造进去就清不掉了）。
 */
public final class BizGenDatabase implements AutoCloseable {

    /** 业务库用哪个账号。 */
    public static final String ACCOUNT = SdpApp.BIZ_API.transactionalAccount();

    private final HikariDataSource dataSource;
    private final JdbcBizGenStore store;
    private final JdbcRegionSource reference;

    /**
     * @param address   交易库的地址，主机名:端口
     * @param password  {@link #ACCOUNT} 的密码
     * @param threads   几个线程同时写；连接池比它多留一个连接给数行数用
     * @param batchRows 每批多少行
     * @param tables    表名。正式运行用 {@link BizGenTables#DEFAULT}，集成测试用临时表
     */
    public BizGenDatabase(String address, String password, int threads, int batchRows, BizGenTables tables) {
        SdpDataSourceSettings settings = new SdpDataSourceSettings();
        settings.setUrl("jdbc:mysql://" + address + "/" + SdpDatabase.BIZ.schema());
        settings.setUsername(ACCOUNT);
        settings.setPassword(password);
        settings.setMaxPoolSize(threads + 1);
        settings.setMinIdle(0);
        // 清理时一条语句最多删 1000 行，写入一条语句最多 1000 行，都用不了几秒；留宽一点，机器忙的时候不至于误报超时
        settings.setQueryTimeout(Duration.ofSeconds(60));
        this.dataSource = SdpDataSourceFactory.create(SdpDatabase.BIZ, settings);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.setQueryTimeout((int) settings.getQueryTimeout().toSeconds());
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        this.store = new JdbcBizGenStore(jdbc, transaction, tables, batchRows);
        this.reference = new JdbcRegionSource(jdbc, tables);
    }

    public GenStore store() {
        return store;
    }

    public ReferenceData reference() {
        return reference;
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
