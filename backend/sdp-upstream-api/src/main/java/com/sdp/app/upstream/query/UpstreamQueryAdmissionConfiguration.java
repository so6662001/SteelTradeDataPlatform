package com.sdp.app.upstream.query;

import com.sdp.engine.admission.VisibleScopeSource;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 查询准入（T-M4-06）在上游查询服务里的接法：可见范围接厂家资格登记。
 *
 * <p>品类有效池、范围外请求两个端口这里没有接，用引擎默认的（有效池没有来源、按不足处理；范围外请求只写日志），
 * 原因和以后怎么接见 backend/README.md“查询准入”。这里不提供任何出数的接口。
 */
@Configuration(proxyBeanMethods = false)
class UpstreamQueryAdmissionConfiguration {

    @Bean
    VisibleScopeSource upstreamVisibleScopeSource(ObjectProvider<QualificationScopeQueries> qualifications) {
        return new QualificationVisibleScopeSource(qualifications);
    }
}
