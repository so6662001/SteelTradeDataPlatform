package com.sdp.engine.admission;

import com.sdp.common.params.ParamReader;
import com.sdp.common.params.disclosure.DisclosureGranularityReader;
import com.sdp.masterdata.category.CategoryDirectory;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * 查询准入的装配。
 *
 * <p>三个端口各有一个最保守的默认实现，应用登记了自己的实现就用应用的：
 * <ul>
 *   <li>可见范围：默认什么都看不到</li>
 *   <li>品类有效池：默认哪一天的家数都不知道，按不足处理，不返回数据（T-M3-11 做完以后接真的）</li>
 *   <li>范围外请求：默认只写日志</li>
 * </ul>
 *
 * <p>{@link QueryAdmission} 只在读得到平台参数、分品类披露粒度和品类树的应用里有。披露粒度的读取入口现在只装在
 * 业务后台和聚合服务（跟着数据库账号的表级授权走），所以别的应用里暂时没有这个组件——没有它就没法出数，
 * 不会退回到不校验（见 backend/README.md“查询准入”）。
 */
@AutoConfiguration(afterName = {
        "com.sdp.params.SdpParamsAutoConfiguration",
        "com.sdp.params.disclosure.SdpDisclosureParamsAutoConfiguration",
        "com.sdp.masterdata.category.persistence.biz.SdpCategoryAutoConfiguration"})
public class SdpQueryAdmissionAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public VisibleScopeSource queryVisibleScopeSource() {
        return VisibleScopeSource.NONE;
    }

    @Bean
    @ConditionalOnMissingBean
    public CategoryPoolSource queryCategoryPoolSource() {
        return CategoryPoolSource.UNAVAILABLE;
    }

    @Bean
    @ConditionalOnMissingBean
    public OutOfScopeRequestSink queryOutOfScopeRequestSink() {
        return new LoggingOutOfScopeRequestSink();
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean({ParamReader.class, DisclosureGranularityReader.class, CategoryDirectory.class})
    public QueryAdmission queryAdmission(VisibleScopeSource scopes, CategoryPoolSource pools,
                                         OutOfScopeRequestSink outOfScope, CategoryDirectory categories,
                                         DisclosureGranularityReader granularities, ParamReader params,
                                         ObjectProvider<Clock> clock) {
        return new QueryAdmission(scopes, pools, outOfScope, categories, granularities, params,
                clock.getIfUnique(() -> Clock.system(QueryAdmission.ZONE)));
    }
}
