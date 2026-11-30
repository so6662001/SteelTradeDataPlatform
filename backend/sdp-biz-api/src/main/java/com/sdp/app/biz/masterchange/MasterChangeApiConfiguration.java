package com.sdp.app.biz.masterchange;

import com.sdp.app.biz.params.DownstreamAudience;
import com.sdp.enterprise.listing.ListingQueries;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import com.sdp.enterprise.qualification.QualificationStatus;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import com.sdp.masterdata.change.ChangeClock;
import com.sdp.masterdata.change.MasterChangeAudience;
import com.sdp.masterdata.change.persistence.biz.MasterChangeAdminConfiguration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * 运营后台的主数据变更流程要用的管理组件（变更单、影响评估、复核、到期生效、归一回补批次）。主数据模块里它们不是自动配置，
 * 只有业务后台在这里引入；字典版本号的只读入口 DictVersions 是主数据模块自动配置的。
 *
 * <p>“哪些厂家有某些大类的资格、哪些下游申报了某些大类”在这里接到企业模块上：配置项
 * {@code sdp.masterdata.change.audience-source}。{@code enterprise}（默认）问厂家资格认证和上架画像；
 * {@code memory} 不登记这个 Bean，主数据模块退回它自带的放在内存里的名单（默认是空的），只给测试用。
 */
@Configuration(proxyBeanMethods = false)
@Import(MasterChangeAdminConfiguration.class)
public class MasterChangeApiConfiguration {

    static final String AUDIENCE_SOURCE_PROPERTY = "sdp.masterdata.change.audience-source";

    @Bean
    @ConditionalOnProperty(name = AUDIENCE_SOURCE_PROPERTY, havingValue = "enterprise", matchIfMissing = true)
    MasterChangeAudience masterChangeAudience(ObjectProvider<JdbcQualificationStore> qualifications,
            ObjectProvider<QualificationScopeQueries> scope, ObjectProvider<DownstreamAudience> downstream,
            ObjectProvider<ListingQueries> listings, ChangeClock clock) {
        return new QualificationMasterChangeAudience(
                (before, limit) -> qualifications.getObject().pageByStatus(QualificationStatus.APPROVED, before,
                        limit),
                enterpriseId -> scope.getObject().ownCategoriesOf(enterpriseId),
                (batchSize, consumer) -> downstream.getObject().forEachBatch(batchSize, consumer),
                (ids, at) -> listings.getObject().declaredByProfileAt(ids, at), ListingQueries.MAX_IDS, clock::now);
    }
}
