package com.sdp.masterdata.material.persistence.biz;

import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.masterdata.material.DefaultMaterialDictionary;
import com.sdp.masterdata.material.MaterialDictionary;
import com.sdp.masterdata.mill.BrandDictionary;
import com.sdp.masterdata.mill.BrandNameQueries;
import com.sdp.masterdata.mill.DefaultBrandDictionary;
import com.sdp.masterdata.mill.InMemoryQualifiedCategoryLookup;
import com.sdp.masterdata.mill.QualifiedCategoryLookup;
import com.sdp.masterdata.mill.persistence.biz.JdbcMillStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 引用了主数据模块、配置了业务库的应用自动有材质字典和生产厂家与品牌字典的只读入口
 * （{@link MaterialDictionary}、{@link BrandDictionary}）。只是登记组件，启动时不查库。
 *
 * <p>{@link DefaultMaterialDictionary} 同时是品类树要的 {@code MaterialGradeLookup}：有了它，保存兼容性规则时就会核对牌号。
 *
 * <p>业务后台以外的应用要真的去读，还要先给它的数据库账号表级只读授权（见 backend/README.md“材质、生产厂家与品牌”）。
 * 管理用的组件（页面查询、变更的校验和生效）不在这里，由业务后台自己引入 {@link MaterialAdminConfiguration}。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpMaterialAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public JdbcMaterialStore sdpMaterialStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcMaterialStore(bizJdbcTemplate);
    }

    @Bean
    @ConditionalOnMissingBean(MaterialDictionary.class)
    public DefaultMaterialDictionary sdpMaterialDictionary(JdbcMaterialStore materialStore) {
        return new DefaultMaterialDictionary(materialStore);
    }

    @Bean
    @ConditionalOnMissingBean
    public JdbcMillStore sdpMillStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcMillStore(bizJdbcTemplate);
    }

    /**
     * 厂家资格（T-M1-08）接进来以前的默认回答：谁都没有资格大类，于是品牌关联不上企业，也没有任何本厂品牌。
     * 应用里登记了自己的 {@link QualifiedCategoryLookup} 就用应用的。
     */
    @Bean
    @ConditionalOnMissingBean(QualifiedCategoryLookup.class)
    public InMemoryQualifiedCategoryLookup sdpQualifiedCategoryLookup() {
        return new InMemoryQualifiedCategoryLookup();
    }

    @Bean
    @ConditionalOnMissingBean(BrandDictionary.class)
    public DefaultBrandDictionary sdpBrandDictionary(JdbcMillStore millStore, QualifiedCategoryLookup qualifications) {
        return new DefaultBrandDictionary(millStore, qualifications);
    }

    /** 只读品牌一张表的入口：只要品牌名称的应用用它，账号只要对 md_brand 有只读权限。 */
    @Bean
    @ConditionalOnMissingBean
    public BrandNameQueries sdpBrandNameQueries(JdbcMillStore millStore) {
        return new BrandNameQueries(millStore);
    }
}
