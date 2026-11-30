package com.sdp.enterprise.listing;

import com.sdp.common.audit.AuditLogger;
import com.sdp.common.datasource.SdpDataSources;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.params.EffectiveContentReader;
import com.sdp.common.params.ParamReader;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.SdpEnterpriseAutoConfiguration;
import com.sdp.enterprise.admission.AcceptedCategoryLookup;
import com.sdp.enterprise.admission.SdpAdmissionAutoConfiguration;
import com.sdp.enterprise.admission.persistence.biz.JdbcAdmissionStore;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.listing.persistence.biz.JdbcAnonymousCodeStore;
import com.sdp.enterprise.listing.persistence.biz.JdbcDeclarationCheckStore;
import com.sdp.enterprise.listing.persistence.biz.JdbcDeclarationStore;
import com.sdp.enterprise.listing.persistence.biz.JdbcListingStore;
import com.sdp.enterprise.listing.persistence.biz.JdbcScaleBandStore;
import com.sdp.enterprise.listing.persistence.biz.SdpListingStoreAutoConfiguration;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.enterprise.status.SectorStatusReader;
import java.security.SecureRandom;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 配置了业务库和审计的应用自动有上架、画像与经营大类的服务，分两半：
 * <ul>
 *   <li>企业自己的一半（下游业务服务用）：{@link ListingService}，以及给别的模块读的 {@link ListingQueries}；</li>
 *   <li>运营的一半，只在业务后台：{@link ListingReviewService}、{@link AnonymousCodeService}、
 *       {@link DeclarationCheckService}、退出板块时自动下架的 {@link ListingExitListener}、
 *       规模档（非钢材）这一种规则型变更和它的副本同步。</li>
 * </ul>
 *
 * <p>别的模块的东西经小接口进来，应用里没有登记实现时用这里的默认：地区用 {@link InMemoryListingRegionLookup#prototypeCatalog()}
 * 的固定清单，品牌没有可选项，价格开关和资格大类重合都是“不知道”，数据池周期按参数“池变更频率”算。
 * 经营大类的受理范围用准入那边的 {@link AcceptedCategoryLookup}。应用里没有通知组件时通知只写日志。
 */
@AutoConfiguration(after = {SdpListingStoreAutoConfiguration.class, SdpEnterpriseAutoConfiguration.class,
        SdpAdmissionAutoConfiguration.class},
        afterName = {"com.sdp.audit.SdpAuditAutoConfiguration", "com.sdp.common.id.persistence.biz.SdpIdAutoConfiguration",
                "com.sdp.notify.persistence.biz.SdpNotifyAutoConfiguration", "com.sdp.params.SdpParamsAutoConfiguration"})
@ConditionalOnBean({JdbcListingStore.class, JdbcAdmissionStore.class})
public class SdpListingAutoConfiguration {

    private static final Clock CLOCK = Clock.system(EnterpriseTime.ZONE);

    /** 地区字典接进来以前的固定清单；应用里有了别的 ListingRegionLookup 就不再有这一个。 */
    @Bean
    @ConditionalOnMissingBean(ListingRegionLookup.class)
    public ListingRegionLookup sdpListingRegionLookup() {
        return InMemoryListingRegionLookup.prototypeCatalog();
    }

    /** 品牌主数据接进来以前没有可选的代理品牌。 */
    @Bean
    @ConditionalOnMissingBean(ListingBrandLookup.class)
    public ListingBrandLookup sdpListingBrandLookup() {
        return ListingBrandLookup.NONE;
    }

    /** “是否提供价格”取自接入配置里的价格上传开关（M2）；接进来以前是“不知道”。 */
    @Bean
    @ConditionalOnMissingBean(PriceUploadLookup.class)
    public PriceUploadLookup sdpListingPriceUploadLookup() {
        return PriceUploadLookup.UNKNOWN;
    }

    /** 厂家的资格大类和企业的经营大类有没有重合；厂家资格接进来以前是“不知道”。 */
    @Bean
    @ConditionalOnMissingBean(TargetOverlapLookup.class)
    public TargetOverlapLookup sdpListingTargetOverlapLookup() {
        return TargetOverlapLookup.UNKNOWN;
    }

    /** 数据池有自己的周期日历以前，按参数“池变更频率”算下一个周期从哪天开始。 */
    @Bean
    @ConditionalOnMissingBean(PoolCycleCalendar.class)
    public PoolCycleCalendar sdpListingPoolCycleCalendar(ObjectProvider<ParamReader> params) {
        return PoolCycleCalendar.byFrequency(params::getIfAvailable);
    }

    /**
     * 规模档（非钢材）的分界值从副本表读。业务后台读得到规则本身，在下面“运营的一半”里另有直接读规则的来源
     * （里面的配置先登记，有了它这里就不再登记）。
     */
    @Bean
    @ConditionalOnMissingBean(ScaleBandSource.class)
    public ScaleBandSource sdpListingScaleBandSource(JdbcScaleBandStore store) {
        return new StoredScaleBandSource(store);
    }

    @Bean
    @ConditionalOnMissingBean
    public ListingViewAssembler sdpListingViewAssembler(JdbcListingStore listings, JdbcDeclarationStore declarations,
            BuyerQueries buyers, AcceptedCategoryLookup categories, ListingRegionLookup regions,
            ListingBrandLookup brands, ScaleBandSource scaleBands) {
        return new ListingViewAssembler(listings, declarations, buyers, categories, regions, brands, scaleBands);
    }

    @Bean
    @ConditionalOnMissingBean
    public ListingNotifier sdpListingNotifier(ObjectProvider<NotificationPublisher> publisher) {
        return new ListingNotifier(publisher.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean
    public ListingEvents sdpListingEvents(ObjectProvider<ListingEventListener> listeners) {
        return new ListingEvents(() -> listeners.orderedStream().toList());
    }

    @Bean
    @ConditionalOnMissingBean
    public ListingQueries sdpListingQueries(JdbcListingStore listings, JdbcDeclarationStore declarations,
            JdbcAdmissionStore admissions) {
        return new ListingQueries(listings, declarations, admissions);
    }

    @Bean
    @ConditionalOnBean(AuditLogger.class)
    @ConditionalOnMissingBean
    public ListingService sdpListingService(JdbcListingStore listings, JdbcDeclarationStore declarations,
            JdbcAdmissionStore admissions, SectorStatusReader sectorStatus, BuyerQueries buyers,
            AcceptedCategoryLookup categories, ListingRegionLookup regions, ListingBrandLookup brands,
            ScaleBandSource scaleBands, PriceUploadLookup prices, TargetOverlapLookup overlaps,
            PoolCycleCalendar poolCycles, ListingViewAssembler views, ListingNotifier notifier, ListingEvents events,
            IdGenerator idGenerator, AuditLogger auditLogger,
            @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate) {
        return new ListingService(listings, declarations, admissions, sectorStatus, buyers,
                new ListingService.Lookups(categories, regions, brands, scaleBands, prices, overlaps, poolCycles),
                views, notifier, events, idGenerator, auditLogger, bizTransactionTemplate, CLOCK);
    }

    /** 运营的一半：只在业务后台。 */
    @Configuration(proxyBeanMethods = false)
    @Conditional(ListingAppConditions.OnBizApi.class)
    @ConditionalOnBean(AuditLogger.class)
    static class Operations {

        @Bean
        @ConditionalOnMissingBean
        AnonymousCodeService sdpListingAnonymousCodeService(JdbcAnonymousCodeStore codes, JdbcListingStore listings,
                BuyerQueries buyers) {
            return new AnonymousCodeService(codes, listings, buyers, new SecureRandom(), CLOCK);
        }

        @Bean
        @ConditionalOnMissingBean
        ListingReviewService sdpListingReviewService(JdbcListingStore listings, JdbcDeclarationStore declarations,
                JdbcEnterpriseStore enterprises, SectorStatusReader sectorStatus, BuyerQueries buyers,
                AnonymousCodeService anonymousCodes, PoolCycleCalendar poolCycles, ListingViewAssembler views,
                ListingNotifier notifier, ListingEvents events, IdGenerator idGenerator, AuditLogger auditLogger,
                @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate) {
            return new ListingReviewService(listings, declarations, enterprises, sectorStatus, buyers, anonymousCodes,
                    poolCycles, views, notifier, events, idGenerator, auditLogger, bizTransactionTemplate, CLOCK);
        }

        /** 企业退出板块时把它从名录下架。 */
        @Bean
        @ConditionalOnMissingBean
        ListingExitListener sdpListingExitListener(ListingReviewService reviews) {
            return new ListingExitListener(reviews);
        }

        /** 审核通过以后才成为有效的购买主体：给已上架的企业在它这里补匿名编号。 */
        @Bean
        @ConditionalOnMissingBean
        ListingBuyerActivationListener sdpListingBuyerActivationListener(AnonymousCodeService anonymousCodes,
                @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate) {
            return new ListingBuyerActivationListener(anonymousCodes, bizTransactionTemplate.getTransactionManager());
        }

        @Bean
        @ConditionalOnBean(ParamReader.class)
        @ConditionalOnMissingBean
        DeclarationCheckService sdpListingDeclarationCheckService(JdbcDeclarationCheckStore checks,
                JdbcListingStore listings, JdbcEnterpriseStore enterprises, ListingQueries queries,
                AcceptedCategoryLookup categories, ListingRegionLookup regions, ObjectProvider<ParamReader> params,
                ListingNotifier notifier, AuditLogger auditLogger,
                @Qualifier(SdpDataSources.BIZ_TX_TEMPLATE) TransactionTemplate bizTransactionTemplate) {
            return new DeclarationCheckService(checks, listings, enterprises, queries, categories, regions,
                    params::getObject, notifier, auditLogger, bizTransactionTemplate, CLOCK);
        }

        /** 规模档（非钢材）的分界值：登记成组件，提交、复核、生效、历史版本都由参数中心给出。 */
        @Bean
        @ConditionalOnMissingBean
        NonSteelScaleBandChangeType sdpNonSteelScaleBandChangeType() {
            return new NonSteelScaleBandChangeType();
        }

        /** 业务后台直接读规则本身。 */
        @Bean
        @ConditionalOnBean(EffectiveContentReader.class)
        @ConditionalOnMissingBean(ScaleBandSource.class)
        RuleScaleBandSource sdpListingRuleScaleBandSource(EffectiveContentReader rules, JdbcScaleBandStore store) {
            return new RuleScaleBandSource(rules, store, CLOCK);
        }

        /** 规则生效和应用启动时，把分界值抄到给下游业务服务读的副本表。 */
        @Bean
        @ConditionalOnBean(RuleScaleBandSource.class)
        @ConditionalOnMissingBean
        ScaleBandCopySync sdpListingScaleBandCopySync(RuleScaleBandSource source) {
            return new ScaleBandCopySync(source);
        }
    }
}
