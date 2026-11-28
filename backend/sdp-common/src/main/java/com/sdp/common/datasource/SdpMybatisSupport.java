package com.sdp.common.datasource;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import com.sdp.common.app.SdpDatabase;
import javax.sql.DataSource;
import org.apache.ibatis.session.ExecutorType;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * 给一个库建 MyBatis-Plus 的会话工厂。每个库各一个，互不相干。
 */
final class SdpMybatisSupport {

    private SdpMybatisSupport() {
    }

    static SqlSessionFactory sqlSessionFactory(SdpDatabase database, DataSource dataSource,
            SdpDataSourceSettings settings) {
        try {
            MybatisConfiguration configuration = new MybatisConfiguration();
            configuration.setMapUnderscoreToCamelCase(true);
            configuration.setCacheEnabled(false);
            configuration.setDefaultExecutorType(ExecutorType.REUSE);
            configuration.setDefaultStatementTimeout((int) Math.max(1, settings.getQueryTimeout().toSeconds()));

            GlobalConfig globalConfig = new GlobalConfig();
            globalConfig.setBanner(false);
            GlobalConfig.DbConfig dbConfig = new GlobalConfig.DbConfig();
            // 主键由代码给出（雪花标识见 com.sdp.common.id），不用 MyBatis-Plus 自带的生成器：
            // 它的机器号是按网卡和进程号推算的，多个实例之间不保证不重复
            dbConfig.setIdType(IdType.INPUT);
            globalConfig.setDbConfig(dbConfig);

            MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
            factory.setDataSource(dataSource);
            factory.setConfiguration(configuration);
            factory.setGlobalConfig(globalConfig);
            Resource[] mappers = new PathMatchingResourcePatternResolver()
                    .getResources(SdpDataSources.mapperLocations(database));
            if (mappers.length > 0) {
                factory.setMapperLocations(mappers);
            }
            factory.afterPropertiesSet();
            return factory.getObject();
        } catch (Exception e) {
            throw new IllegalStateException("创建" + database.displayName() + "的 MyBatis 会话工厂失败", e);
        }
    }
}
