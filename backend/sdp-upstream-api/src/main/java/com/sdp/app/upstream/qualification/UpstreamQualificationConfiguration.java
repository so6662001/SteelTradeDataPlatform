package com.sdp.app.upstream.qualification;

import com.sdp.enterprise.qualification.QualificationCategoryLookup;
import com.sdp.enterprise.qualification.QualificationGroupLookup;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import com.sdp.enterprise.qualification.SdpQualificationAutoConfiguration.OwnEnterpriseGroupLookup;
import com.sdp.masterdata.category.CategoryDirectory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 厂家资格认证在上游查询服务里的接法。
 *
 * <ul>
 *   <li>资格前置的拦截器，排在登录和权限的检查（最先）之后。</li>
 *   <li>集团成员：这个应用的数据库账号读不到购买主体和集团归并的表，所以可见范围只算企业自己的资格大类
 *       （范围只会少、不会多）。集团主体取并集要等这个应用能读到成员关系，见 backend/README.md“厂家资格认证”。</li>
 *   <li>资格品类从哪里来：配置项 {@code sdp.enterprise.qualification.category-source}。{@code masterdata}（默认）问品类树；
 *       {@code prototype} 不登记这个 Bean，企业模块退回它自带的固定清单，只给测试和演示用。</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
class UpstreamQualificationConfiguration implements WebMvcConfigurer {

    static final String SOURCE_PROPERTY = "sdp.enterprise.qualification.category-source";

    private final ObjectProvider<QualificationScopeQueries> qualifications;

    UpstreamQualificationConfiguration(ObjectProvider<QualificationScopeQueries> qualifications) {
        this.qualifications = qualifications;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new QualificationGateInterceptor(qualifications));
    }

    @Bean
    QualificationGroupLookup upstreamQualificationGroupLookup() {
        return new OwnEnterpriseGroupLookup();
    }

    @Bean
    @ConditionalOnProperty(name = SOURCE_PROPERTY, havingValue = "masterdata", matchIfMissing = true)
    QualificationCategoryLookup upstreamQualificationCategoryLookup(ObjectProvider<CategoryDirectory> directory) {
        return new CategoryDirectoryQualificationLookup(directory);
    }
}
