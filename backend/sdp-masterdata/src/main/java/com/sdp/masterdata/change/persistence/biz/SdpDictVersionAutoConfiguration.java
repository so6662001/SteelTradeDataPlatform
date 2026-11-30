package com.sdp.masterdata.change.persistence.biz;

import com.sdp.common.datasource.SdpDataSources;
import com.sdp.masterdata.change.DictVersionService;
import com.sdp.masterdata.change.DictVersions;
import com.sdp.masterdata.change.InMemoryMasterChangeAudience;
import com.sdp.masterdata.change.MasterChangeAudience;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 引用了主数据模块、配置了业务库的应用自动有字典版本号的只读入口 {@link DictVersions}（字典接口与缓存 T-M1-06 用）。
 * 只是登记组件，启动时不查库。业务后台以外的应用要真的去读，还要先给它的数据库账号表级只读授权
 * （见 backend/README.md“主数据变更流程”）。
 *
 * <p>变更单、复核、生效这些管理用的组件不在这里，由业务后台自己引入 {@link MasterChangeAdminConfiguration}。
 */
@AutoConfiguration
@ConditionalOnBean(name = SdpDataSources.BIZ_JDBC)
public class SdpDictVersionAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public JdbcDictVersionStore sdpDictVersionStore(@Qualifier(SdpDataSources.BIZ_JDBC) JdbcTemplate bizJdbcTemplate) {
        return new JdbcDictVersionStore(bizJdbcTemplate);
    }

    @Bean
    @ConditionalOnMissingBean(DictVersions.class)
    public DictVersionService sdpDictVersionService(JdbcDictVersionStore store) {
        return new DictVersionService(store);
    }

    /**
     * 应用里登记了自己的 {@link MasterChangeAudience}（业务后台接的是厂家资格认证和上架画像）就用应用的；
     * 没有的时候用放在内存里的，默认谁也没有。
     */
    @Bean
    @ConditionalOnMissingBean(MasterChangeAudience.class)
    public InMemoryMasterChangeAudience sdpMasterChangeAudience() {
        return new InMemoryMasterChangeAudience();
    }
}
