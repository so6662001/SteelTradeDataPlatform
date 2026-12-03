package com.sdp.access.price;

import com.sdp.access.AccessTime;
import com.sdp.access.gateway.PriceFieldGate;
import com.sdp.access.gateway.UploadIntakeGate;
import com.sdp.access.gateway.UploadRuleGatewayReader;
import com.sdp.access.price.persistence.biz.JdbcPricePurgeStore;
import com.sdp.access.price.persistence.biz.JdbcPriceUploadStore;
import com.sdp.access.price.persistence.biz.SdpPriceUploadStoreAutoConfiguration;
import com.sdp.access.rule.SdpUploadRuleAutoConfiguration;
import com.sdp.access.setting.SdpUploadSettingAutoConfiguration;
import com.sdp.access.setting.UploadSettingPriceLookup;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.mq.MqProducer;
import com.sdp.common.notify.NotificationPublisher;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 价格上传与字段丢弃（T-M2-05）。配置了业务库的应用按自己有什么组件得到不同的一部分：
 *
 * <ul>
 *   <li>都有：只读入口 {@link PriceUploadReader}；“上传设置查询”里价格那一块的真实现 {@link PriceUploadSettingLookup}
 *       （替换掉 T-M2-03 留的“都没有开启”）；给上传接口丢弃字段的入口 {@link PriceFieldGate}；
 *       规则过滤在前、字段丢弃在后合在一起的入口 {@link UploadIntakeGate}；</li>
 *   <li>有审计、标识生成、通知的：企业自己管价格上传的服务 {@link PriceUploadService} 和清除请求的发送
 *       {@link PricePurgeDispatcher}。</li>
 * </ul>
 * 清除请求的消息发到 {@value #PURGE_TOPIC} 配的主题；没有配或者应用里没有消息生产者时不发，
 * 请求停在“已登记”等补发（执行清除的一方是 T-M2-06、T-M2-11，现在还没有，所以哪个应用都没有配）。
 * 应用可以提供的东西（不提供就用默认的）：{@link PriceUploadEligibility}（默认都有价格上传这一项）、
 * {@link PriceScopeCatalog}（默认范围里的大类、品牌只查写法）、{@link PricePurgePublisher}。
 */
@AutoConfiguration(after = {SdpPriceUploadStoreAutoConfiguration.class, SdpUploadRuleAutoConfiguration.class},
        before = SdpUploadSettingAutoConfiguration.class,
        afterName = {"com.sdp.audit.SdpAuditAutoConfiguration", "com.sdp.common.id.persistence.biz.SdpIdAutoConfiguration",
                "com.sdp.notify.persistence.biz.SdpNotifyAutoConfiguration", "com.sdp.common.mq.SdpMqAutoConfiguration"})
@ConditionalOnBean(JdbcPriceUploadStore.class)
public class SdpPriceUploadAutoConfiguration {

    /** 清除请求发到哪个主题。不配就不发。 */
    public static final String PURGE_TOPIC = "sdp.access.price.purge-topic";

    /** “仅用于本企业自查与行业对标”开放了没有。DN-73 是 P1，N-06 待确认：没有开放，也不给配置项。 */
    private static final boolean SELF_USAGE_AVAILABLE = false;

    private static final Clock CLOCK = Clock.system(AccessTime.ZONE);

    @Bean
    @ConditionalOnMissingBean
    public PriceUploadReader sdpPriceUploadReader(JdbcPriceUploadStore settings) {
        return new PriceUploadReader(settings);
    }

    /** 排在上传设置的自动配置前面：那边看到已经有这个 Bean，就不再给“都没有开启”的那个。 */
    @Bean
    @ConditionalOnMissingBean(UploadSettingPriceLookup.class)
    public UploadSettingPriceLookup sdpPriceUploadSettingLookup(PriceUploadReader reader) {
        return new PriceUploadSettingLookup(reader);
    }

    @Bean
    @ConditionalOnMissingBean
    public PriceFieldGate sdpPriceFieldGate(PriceUploadReader reader) {
        return new PriceFieldGate(reader);
    }

    @Bean
    @ConditionalOnBean(UploadRuleGatewayReader.class)
    @ConditionalOnMissingBean
    public UploadIntakeGate sdpUploadIntakeGate(UploadRuleGatewayReader rules, PriceFieldGate fields) {
        return new UploadIntakeGate(rules, fields);
    }

    @Bean
    @ConditionalOnMissingBean(PriceUploadEligibility.class)
    public PriceUploadEligibility sdpPriceUploadEligibility() {
        return PriceUploadEligibility.ALL;
    }

    @Bean
    @ConditionalOnMissingBean(PriceScopeCatalog.class)
    public PriceScopeCatalog sdpPriceScopeCatalog() {
        return PriceScopeCatalog.ACCEPT_ALL;
    }

    @Bean
    @ConditionalOnBean({AuditLogger.class, IdGenerator.class, NotificationPublisher.class})
    @ConditionalOnMissingBean(PricePurgePublisher.class)
    public PricePurgePublisher sdpPricePurgePublisher(ObjectProvider<MqProducer> producer, Environment environment) {
        String topic = environment.getProperty(PURGE_TOPIC);
        MqProducer mq = producer.getIfAvailable();
        if (topic == null || topic.isBlank() || mq == null) {
            return PricePurgePublisher.NOT_CONNECTED;
        }
        return new MqPricePurgePublisher(mq, topic.strip());
    }

    @Bean
    @ConditionalOnBean({AuditLogger.class, IdGenerator.class, NotificationPublisher.class})
    @ConditionalOnMissingBean
    public PricePurgeDispatcher sdpPricePurgeDispatcher(JdbcPricePurgeStore purges, PricePurgePublisher publisher) {
        return new PricePurgeDispatcher(purges, publisher, CLOCK);
    }

    @Bean
    @ConditionalOnBean({AuditLogger.class, IdGenerator.class, NotificationPublisher.class})
    @ConditionalOnMissingBean
    public PriceUploadService sdpPriceUploadService(JdbcPriceUploadStore settings, JdbcPricePurgeStore purges,
            PriceUploadEligibility eligibility, PriceScopeCatalog catalog, PricePurgeDispatcher dispatcher,
            NotificationPublisher notifications,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate,
            AuditLogger auditLogger, IdGenerator idGenerator) {
        return new PriceUploadService(settings, purges, eligibility, catalog, dispatcher, notifications,
                bizTransactionTemplate, auditLogger, idGenerator, CLOCK,
                SELF_USAGE_AVAILABLE);
    }
}
