package com.sdp.detail.crypto.persistence.detail;

import com.sdp.common.crypto.EnterpriseDataKeyStore;
import com.sdp.common.crypto.FieldCrypto;
import com.sdp.common.crypto.MasterKeyPort;
import com.sdp.common.crypto.SdpCryptoAutoConfiguration;
import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 配置了明细库的应用自动有字段加密组件 {@link FieldCrypto}：数据密钥存明细库，主密钥走密钥端口。
 *
 * <p>没有密钥端口（既没接密钥管理服务，也没配置本地主密钥）时启动失败：
 * 能访问明细库的应用要处理价格和金额，不允许在没有密钥的情况下运行。
 */
@AutoConfiguration(after = {SdpDataSourceAutoConfiguration.class, SdpCryptoAutoConfiguration.class})
@ConditionalOnBean(name = SdpDataSources.DETAIL_JDBC)
public class SdpDetailCryptoAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(EnterpriseDataKeyStore.class)
    public EnterpriseDataKeyStore enterpriseDataKeyStore(
            @Qualifier(SdpDataSources.DETAIL_JDBC) JdbcTemplate detailJdbcTemplate) {
        return new JdbcEnterpriseDataKeyStore(detailJdbcTemplate);
    }

    @Bean
    @ConditionalOnMissingBean(FieldCrypto.class)
    public FieldCrypto fieldCrypto(ObjectProvider<MasterKeyPort> masterKeyPort, EnterpriseDataKeyStore keyStore) {
        MasterKeyPort port = masterKeyPort.getIfAvailable();
        if (port == null) {
            throw new IllegalStateException("没有配置主密钥的来源，字段加密用不了。本地和测试环境设置环境变量 "
                    + "SDP_CRYPTO_LOCAL_MASTER_KEY（Base64 编码的 32 个字节，测试环境的值在 deploy/env.defaults）；"
                    + "生产环境接密钥管理服务");
        }
        return new FieldCrypto(port, keyStore);
    }
}
