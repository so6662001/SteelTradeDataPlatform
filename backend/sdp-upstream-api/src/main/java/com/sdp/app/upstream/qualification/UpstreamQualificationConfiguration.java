package com.sdp.app.upstream.qualification;

import com.sdp.enterprise.qualification.QualificationCategoryLookup;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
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
 *   <li>集团成员：这里不登记自己的 {@code QualificationGroupLookup}，用企业模块默认的那个——按购买主体和已生效的集团归并
 *       算成员，可见范围是各成员企业有效资格大类的并集。这个应用的数据库账号为此对购买主体、集团归并关系两张表有只读权限。
 *       资格前置不取并集：一家企业自己没有有效资格，集团里别的成员有也进不来。</li>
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
    @ConditionalOnProperty(name = SOURCE_PROPERTY, havingValue = "masterdata", matchIfMissing = true)
    QualificationCategoryLookup upstreamQualificationCategoryLookup(ObjectProvider<CategoryDirectory> directory) {
        return new CategoryDirectoryQualificationLookup(directory);
    }
}
