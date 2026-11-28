package com.sdp.common.datasource;

import com.sdp.common.app.SdpDatabase;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Map;
import javax.sql.DataSource;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.mapper.MapperScannerConfigurer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 按配置登记交易库各库的数据源。配置了 sdp.datasource.库名.url 的库才登记，一个库一套：
 * 连接池、事务管理器、事务模板、JdbcTemplate、MyBatis-Plus 的会话工厂和 Mapper 扫描。
 *
 * <p>不引入分库分表中间件：一个库就是一个普通的连接池，数据的切分由 TiDB 自己做。
 *
 * <p>登记之前先过 {@link SdpDataSourceGuard}：应用配置了它不该用的库，启动失败。
 * 事实库（分析库）的数据源不在这里建，在聚合引擎模块里（只有它能访问事实库）。
 */
public class SdpDataSourceRegistrar implements ImportBeanDefinitionRegistrar, EnvironmentAware, BeanFactoryAware {

    private static final Logger log = LoggerFactory.getLogger(SdpDataSourceRegistrar.class);

    private Environment environment;
    private BeanFactory beanFactory;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void setBeanFactory(BeanFactory beanFactory) {
        this.beanFactory = beanFactory;
    }

    @Override
    public void registerBeanDefinitions(AnnotationMetadata metadata, BeanDefinitionRegistry registry) {
        Map<String, SdpDataSourceSettings> configured = Binder.get(environment)
                .bind(SdpDataSources.PROPERTY_PREFIX, Bindable.mapOf(String.class, SdpDataSourceSettings.class))
                .orElse(Map.of());
        String applicationName = environment.getProperty("spring.application.name", "");
        SdpDataSourceGuard.check(applicationName, configured);

        for (SdpDatabase database : SdpDatabase.values()) {
            SdpDataSourceSettings settings = configured.get(database.segment());
            if (!database.inTransactionalDatabase() || settings == null || !settings.hasUrl()) {
                continue;
            }
            register(registry, database, settings);
            log.info("已配置{}的数据源，账号 {}", database.displayName(), settings.getUsername());
        }
    }

    private void register(BeanDefinitionRegistry registry, SdpDatabase database, SdpDataSourceSettings settings) {
        String dataSourceName = SdpDataSources.dataSource(database);
        String txManagerName = SdpDataSources.transactionManager(database);
        String factoryName = SdpDataSources.sqlSessionFactory(database);
        String templateName = SdpDataSources.sqlSessionTemplate(database);
        int queryTimeoutSeconds = (int) Math.max(1, settings.getQueryTimeout().toSeconds());

        registry.registerBeanDefinition(dataSourceName, BeanDefinitionBuilder
                .genericBeanDefinition(HikariDataSource.class, () -> SdpDataSourceFactory.create(database, settings))
                .setDestroyMethodName("close").getBeanDefinition());

        registry.registerBeanDefinition(txManagerName, dependsOn(dataSourceName, BeanDefinitionBuilder
                .genericBeanDefinition(DataSourceTransactionManager.class,
                        () -> new DataSourceTransactionManager(dataSource(dataSourceName)))));

        registry.registerBeanDefinition(SdpDataSources.transactionTemplate(database), dependsOn(txManagerName,
                BeanDefinitionBuilder.genericBeanDefinition(TransactionTemplate.class, () -> new TransactionTemplate(
                        beanFactory.getBean(txManagerName, PlatformTransactionManager.class)))));

        registry.registerBeanDefinition(SdpDataSources.jdbcTemplate(database), dependsOn(dataSourceName,
                BeanDefinitionBuilder.genericBeanDefinition(JdbcTemplate.class, () -> {
                    JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource(dataSourceName));
                    jdbcTemplate.setQueryTimeout(queryTimeoutSeconds);
                    return jdbcTemplate;
                })));

        registry.registerBeanDefinition(SdpDataSources.namedJdbcTemplate(database), dependsOn(
                SdpDataSources.jdbcTemplate(database),
                BeanDefinitionBuilder.genericBeanDefinition(NamedParameterJdbcTemplate.class,
                        () -> new NamedParameterJdbcTemplate(beanFactory.getBean(
                                SdpDataSources.jdbcTemplate(database), JdbcTemplate.class)))));

        registry.registerBeanDefinition(factoryName, dependsOn(dataSourceName, BeanDefinitionBuilder
                .genericBeanDefinition(SqlSessionFactory.class,
                        () -> SdpMybatisSupport.sqlSessionFactory(database, dataSource(dataSourceName), settings))));

        registry.registerBeanDefinition(templateName, dependsOn(factoryName, BeanDefinitionBuilder
                .genericBeanDefinition(SqlSessionTemplate.class, () -> new SqlSessionTemplate(
                        beanFactory.getBean(factoryName, SqlSessionFactory.class)))));

        // Mapper 按包归属：persistence.库名 包里带 @Mapper 的接口，用这个库的会话
        BeanDefinitionBuilder scanner = BeanDefinitionBuilder.genericBeanDefinition(MapperScannerConfigurer.class);
        scanner.addPropertyValue("basePackage", SdpDataSources.mapperPackage(database));
        scanner.addPropertyValue("annotationClass", Mapper.class);
        scanner.addPropertyValue("sqlSessionTemplateBeanName", templateName);
        registry.registerBeanDefinition(SdpDataSources.mapperScanner(database), scanner.getBeanDefinition());
    }

    private DataSource dataSource(String name) {
        return beanFactory.getBean(name, DataSource.class);
    }

    private static AbstractBeanDefinition dependsOn(String dependency, BeanDefinitionBuilder builder) {
        return builder.addDependsOn(dependency).getBeanDefinition();
    }
}
