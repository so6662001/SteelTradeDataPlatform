package com.sdp.app.biz.qualification;

import com.sdp.app.biz.session.ProvisionalUpstreamContextProvider;
import com.sdp.app.biz.session.UpstreamContextProvider;
import com.sdp.enterprise.qualification.QualificationCategoryLookup;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import com.sdp.masterdata.category.CategoryDirectory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * 厂家资格认证在业务后台里的接法。
 *
 * <ul>
 *   <li>资格品类从哪里来：配置项 {@code sdp.enterprise.qualification.category-source}。{@code masterdata}（默认）问品类树；
 *       {@code prototype} 不登记这个 Bean，企业模块退回它自带的固定清单，只给测试和演示用。</li>
 *   <li>会话里上游的资格状态从哪里来：配置项 {@code sdp.biz.session.qualification-source}。{@code provisional}（默认）
 *       还是身份替身按种子企业给的固定值；{@code qualification} 读厂家资格的表。默认没有换，是因为种子账号各自的资格状态
 *       （已通过、未申请、待初审、已驳回）现在只在替身里有，资格表里没有这几家的行，换了以后本地页面就都成了未申请。</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
class QualificationApiConfiguration {

    static final String SOURCE_PROPERTY = "sdp.enterprise.qualification.category-source";
    static final String SESSION_SOURCE_PROPERTY = "sdp.biz.session.qualification-source";

    @Bean
    @ConditionalOnProperty(name = SOURCE_PROPERTY, havingValue = "masterdata", matchIfMissing = true)
    QualificationCategoryLookup bizQualificationCategoryLookup(ObjectProvider<CategoryDirectory> directory) {
        return new CategoryDirectoryQualificationLookup(directory);
    }

    @Bean
    @Primary
    @ConditionalOnProperty(name = SESSION_SOURCE_PROPERTY, havingValue = "qualification")
    UpstreamContextProvider qualificationUpstreamContextProvider(QualificationScopeQueries qualifications,
            ProvisionalUpstreamContextProvider provisional) {
        return new QualificationUpstreamContextProvider(qualifications, provisional);
    }
}
