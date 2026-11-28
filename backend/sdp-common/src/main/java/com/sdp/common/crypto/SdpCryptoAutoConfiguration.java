package com.sdp.common.crypto;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * 配置了 sdp.crypto.local-master-key 时，用本地替身当密钥端口。只用于本地和测试环境。
 *
 * <p>没配置就没有密钥端口。需要加解密的应用（能访问明细库的三个）这时启动失败，见 sdp-detail 模块。
 * 生产环境接密钥管理服务的实现（另行提供一个 {@link MasterKeyPort} 的 Bean），不配置本地主密钥。
 */
@AutoConfiguration
public class SdpCryptoAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(SdpCryptoAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean(MasterKeyPort.class)
    @ConditionalOnExpression("'${sdp.crypto.local-master-key:}' != ''")
    public MasterKeyPort localMasterKeyPort(@Value("${sdp.crypto.local-master-key}") String base64Key) {
        log.warn("字段加密正在使用本地主密钥替身，只能用于本地和测试环境");
        return new LocalMasterKeyPort(base64Key);
    }
}
