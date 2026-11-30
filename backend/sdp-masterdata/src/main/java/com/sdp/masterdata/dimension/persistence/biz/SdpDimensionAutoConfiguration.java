package com.sdp.masterdata.dimension.persistence.biz;

import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.PlatformParams;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.persistence.biz.SdpCategoryAutoConfiguration;
import com.sdp.masterdata.dimension.DefaultDimensionDirectory;
import com.sdp.masterdata.dimension.DimensionDirectory;
import java.math.BigDecimal;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 引用了主数据模块、配置了业务库的应用自动有统计维度的查询入口 {@link DimensionDirectory}。只是登记组件，启动时不查库。
 *
 * <p>业务后台以外的应用要真的去读，还要先给它的数据库账号表级只读授权（见 backend/README.md“统计维度、分段与取值表”）。
 * 管理用的组件（页面查询、变更的校验和生效）不在这里，由业务后台自己引入 {@link DimensionAdminConfiguration}。
 */
@AutoConfiguration(after = SdpCategoryAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpDimensionAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public JdbcDimensionStore sdpDimensionStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcDimensionStore(bizJdbcTemplate);
    }

    @Bean
    @ConditionalOnBean(CategoryDirectory.class)
    @ConditionalOnMissingBean(DimensionDirectory.class)
    public DefaultDimensionDirectory sdpDimensionDirectory(CategoryDirectory categories, JdbcDimensionStore store,
            ObjectProvider<ParamReader> params) {
        return new DefaultDimensionDirectory(categories, store, toleranceFrom(params));
    }

    /**
     * 外径匹配容差走参数中心的缓存。用到的时候才去找参数中心的组件：读不到时抛参数中心的错误，不拿一个值顶替。
     */
    static Supplier<BigDecimal> toleranceFrom(ObjectProvider<ParamReader> params) {
        return () -> params.getObject().snapshot().decimal(PlatformParams.INGEST_OUTER_DIAMETER_TOLERANCE_MM);
    }
}
