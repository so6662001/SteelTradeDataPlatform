package com.sdp.access;

import com.sdp.access.gateway.AccessCredentialReader;
import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.persistence.biz.JdbcAccessCallLogStore;
import com.sdp.access.persistence.biz.JdbcAccessSecretStore;
import com.sdp.access.persistence.biz.SdpAccessStoreAutoConfiguration;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.crypto.MasterKeyPort;
import com.sdp.common.crypto.SdpCryptoAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 接入应用、密钥与沙箱（T-M2-01）。配置了业务库的应用按自己有什么组件得到不同的一部分：
 *
 * <ul>
 *   <li>都有：调用日志的写入入口、调用日志的查询；</li>
 *   <li>有密钥端口（{@link MasterKeyPort}）的：密钥的加解密，和给网关的只读入口 {@link AccessCredentialReader}；</li>
 *   <li>有审计的：平台运营的查看与停用启用、并行期到时让旧密钥失效的入口；</li>
 *   <li>有审计、密钥端口、参数中心，并且应用里提供了 {@link AccessAdmissionLookup} 的（下游业务服务）：
 *       企业自己创建应用、轮换密钥、改白名单、停用启用的服务；</li>
 *   <li>配置了 sdp.access.rotation.finish-interval 的（业务后台服务）：定时跑并行期结束的检查。</li>
 * </ul>
 */
@AutoConfiguration(after = {SdpAccessStoreAutoConfiguration.class, SdpCryptoAutoConfiguration.class},
        afterName = {"com.sdp.audit.SdpAuditAutoConfiguration", "com.sdp.common.id.persistence.biz.SdpIdAutoConfiguration",
                "com.sdp.params.SdpParamsAutoConfiguration"})
@ConditionalOnBean(JdbcAccessAppStore.class)
public class SdpAccessAutoConfiguration {

    /** 定时检查并行期的间隔。不配就不跑。 */
    public static final String FINISH_INTERVAL = "sdp.access.rotation.finish-interval";

    private static final Clock CLOCK = Clock.system(AccessTime.ZONE);
    private static final int SECONDS_PER_MINUTE = 60;

    @Bean
    @ConditionalOnMissingBean
    public AccessKeyGenerator sdpAccessKeyGenerator() {
        return new AccessKeyGenerator();
    }

    @Bean
    @ConditionalOnBean(MasterKeyPort.class)
    @ConditionalOnMissingBean
    public AccessSecretVault sdpAccessSecretVault(MasterKeyPort masterKeyPort) {
        return new AccessSecretVault(masterKeyPort);
    }

    /**
     * 应用里没有别的 {@link AccessQuotaLookup} 时，限流配额用平台默认值：参数“限流（每家企业每秒）”乘 60、“单次批量上限（行数）”。
     * 给企业看配额的应用（下游业务服务）自己提供一个按企业读生效值的实现，不用这一个。
     */
    @Bean
    @ConditionalOnBean(ParamReader.class)
    @ConditionalOnMissingBean(AccessQuotaLookup.class)
    public AccessQuotaLookup sdpAccessQuotaLookup(ParamReader params) {
        return enterpriseId -> {
            ParamSnapshot snapshot = params.snapshot();
            return new AccessQuota(snapshot.intValue(PlatformParams.INGEST_RATE_LIMIT_PER_SECOND) * SECONDS_PER_MINUTE,
                    snapshot.intValue(PlatformParams.INGEST_BATCH_MAX_ROWS));
        };
    }

    @Bean
    @ConditionalOnMissingBean
    public AccessCallLogWriter sdpAccessCallLogWriter(JdbcAccessCallLogStore logs) {
        return new AccessCallLogWriter(logs, CLOCK);
    }

    @Bean
    @ConditionalOnMissingBean
    public AccessCallLogQueries sdpAccessCallLogQueries(JdbcAccessCallLogStore logs, JdbcAccessAppStore apps) {
        return new AccessCallLogQueries(logs, apps, CLOCK);
    }

    @Bean
    @ConditionalOnBean(AccessSecretVault.class)
    @ConditionalOnMissingBean
    public AccessCredentialReader sdpAccessCredentialReader(JdbcAccessAppStore apps, JdbcAccessSecretStore secrets,
            AccessSecretVault vault) {
        return new AccessCredentialReader(apps, secrets, vault, CLOCK);
    }

    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public AccessAppSupport sdpAccessAppSupport(JdbcAccessAppStore apps, JdbcAccessSecretStore secrets,
            JdbcAccessCallLogStore logs,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            AuditLogger auditLogger, ObjectProvider<AccessAppListener> listeners) {
        return new AccessAppSupport(apps, secrets, logs, bizTransactionTemplate, auditLogger,
                listeners.orderedStream().toList(), CLOCK);
    }

    @Bean
    @ConditionalOnBean({AccessAppSupport.class, AccessSecretVault.class, AccessAdmissionLookup.class,
            IdGenerator.class, ParamReader.class})
    @ConditionalOnMissingBean
    public AccessAppService sdpAccessAppService(AccessAppSupport support, AccessSecretVault vault,
            AccessKeyGenerator generator, AccessAdmissionLookup admission, IdGenerator idGenerator,
            ParamReader params) {
        return new AccessAppService(support, vault, generator, admission, idGenerator,
                () -> params.snapshot().intValue(PlatformParams.INGEST_KEY_ROTATION_PARALLEL_DAYS));
    }

    @Bean
    @ConditionalOnBean(AccessAppSupport.class)
    @ConditionalOnMissingBean
    public AccessAppOpsService sdpAccessAppOpsService(AccessAppSupport support) {
        return new AccessAppOpsService(support);
    }

    @Bean
    @ConditionalOnBean(AccessAppSupport.class)
    @ConditionalOnMissingBean
    public AccessRotationFinisher sdpAccessRotationFinisher(AccessAppSupport support) {
        return new AccessRotationFinisher(support);
    }

    @Bean
    @ConditionalOnBean(AccessRotationFinisher.class)
    @ConditionalOnProperty(name = FINISH_INTERVAL)
    @ConditionalOnMissingBean
    public AccessRotationScheduler sdpAccessRotationScheduler(AccessRotationFinisher finisher,
            Environment environment) {
        return new AccessRotationScheduler(finisher, environment.getRequiredProperty(FINISH_INTERVAL, Duration.class));
    }
}
