package com.sdp.app.biz.material;

import com.sdp.enterprise.EnterpriseProfileService;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import com.sdp.masterdata.mill.BrandOwnerNameLookup;
import com.sdp.masterdata.mill.QualifiedCategoryLookup;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 生产厂家与品牌要问企业模块的两件事在这里接上（主数据模块和企业模块互相不依赖，接线只能放在应用里）。
 * <ul>
 *   <li>企业的资格大类：配置项 {@code sdp.masterdata.mill.qualification-source}。{@code qualification}（默认）问厂家资格认证
 *       登记的资格大类；{@code memory} 不登记这个 Bean，主数据模块退回它自带的放在内存里的清单（默认是空的），只给测试用。</li>
 *   <li>品牌登记在哪家企业名下的名称：问企业档案。</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
class MaterialLookupConfiguration {

    static final String QUALIFICATION_SOURCE_PROPERTY = "sdp.masterdata.mill.qualification-source";

    @Bean
    @ConditionalOnProperty(name = QUALIFICATION_SOURCE_PROPERTY, havingValue = "qualification", matchIfMissing = true)
    QualifiedCategoryLookup millQualifiedCategoryLookup(ObjectProvider<QualificationScopeQueries> scope) {
        return new QualificationScopeCategoryLookup(enterpriseId -> scope.getObject().ownCategoriesOf(enterpriseId));
    }

    @Bean
    BrandOwnerNameLookup brandOwnerNameLookup(ObjectProvider<EnterpriseProfileService> profiles) {
        return enterpriseIds -> profiles.getObject().namesOf(enterpriseIds);
    }
}
