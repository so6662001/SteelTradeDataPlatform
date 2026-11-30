package com.sdp.common.auth.web;

import com.sdp.common.app.ConditionalOnPageApp;
import com.sdp.common.app.SdpApp;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditSide;
import com.sdp.common.auth.ActivePortalStore;
import com.sdp.common.auth.LoginAuthenticator;
import com.sdp.common.auth.LoginSessions;
import com.sdp.common.auth.event.AuditingSecurityEventListener;
import com.sdp.common.auth.event.LoggingSecurityEventListener;
import com.sdp.common.auth.event.SecurityEventListener;
import com.sdp.common.auth.event.SecurityEventPublisher;
import com.sdp.common.auth.persistence.biz.SdpAuthPersistenceAutoConfiguration;
import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * 有页面接口的应用引入 sdp-common 就自动生效：解析登录态、填请求上下文、检查权限、默认拒绝。
 *
 * <p>应用自己要做的有两件事，缺一件应用就起不来：
 * <ul>
 *   <li>让容器里有一个 {@link LoginAuthenticator}（配置身份端口 sdp.ports.identity.provider 就有）。不会退回“谁都不用登录”。</li>
 *   <li>让容器里有一个 {@link AuditLogger}（引用 sdp-audit 并配置审计库就有）。登录、切换身份、被拒绝的访问都要写进审计库，
 *       不会退回“只写日志”。</li>
 * </ul>
 *
 * <p>可调的配置项：sdp.auth.trusted-origins（反向代理改写了 Host 时，把页面的来源写在这里，见 {@link CrossSiteRequestGuard}）。
 */
@AutoConfiguration(after = SdpAuthPersistenceAutoConfiguration.class)
@ConditionalOnPageApp
public class SdpAuthAutoConfiguration {

    @Bean
    public LoggingSecurityEventListener sdpLoggingSecurityEventListener() {
        return new LoggingSecurityEventListener();
    }

    /** 把需要留痕的事写进审计库。{@link AuditLogger} 用到的时候才取：它在 sdp-audit 的自动配置里，登记得比这里晚。 */
    @Bean
    public AuditingSecurityEventListener sdpAuditingSecurityEventListener(ObjectProvider<AuditLogger> auditLogger,
            ObjectProvider<Clock> clock, Environment environment) {
        SdpApp app = SdpApp.fromArtifactId(environment.getProperty("spring.application.name"));
        return new AuditingSecurityEventListener(auditLogger::getObject, sideOf(app),
                clock.getIfUnique(Clock::systemUTC));
    }

    /**
     * 不知道当事人在哪一端的事（没有登录、凭据无效）记在哪一端：上游查询服务记上游厂家端，下游业务服务记下游经销端；
     * 业务后台三个端共用，分不出请求是哪个端的页面发的，记平台运营后台（审计行里另有“由哪个应用写入”一列）。
     */
    static AuditSide sideOf(SdpApp app) {
        return switch (app) {
            case UPSTREAM_API -> AuditSide.UPSTREAM;
            case DOWNSTREAM_API -> AuditSide.DOWNSTREAM;
            default -> AuditSide.PLATFORM;
        };
    }

    @Bean
    @ConditionalOnMissingBean
    public SecurityEventPublisher sdpSecurityEventPublisher(ObjectProvider<SecurityEventListener> listeners,
            ObjectProvider<Clock> clock) {
        return new SecurityEventPublisher(listeners.orderedStream().toList(), clock.getIfUnique(Clock::systemUTC));
    }

    @Bean
    @ConditionalOnMissingBean
    public LoginSessions sdpLoginSessions(ObjectProvider<ActivePortalStore> store, SecurityEventPublisher events,
            ObjectProvider<Clock> clock, Environment environment) {
        ActivePortalStore activePortalStore = store.getIfAvailable();
        if (activePortalStore == null) {
            throw new AccessConfigurationException(
                    "应用 " + environment.getProperty("spring.application.name") + " 有页面接口，但是没有配置业务库。"
                            + "同时有上游和下游身份的账号“现在在哪一端”记在业务库的 identity_active_portal 表里",
                    "配置业务库的数据源（sdp.datasource.biz.*）。");
        }
        return new LoginSessions(activePortalStore, events, clock.getIfUnique(Clock::systemUTC));
    }

    /** 有页面接口的应用必须配置登录态从哪里来。不是 Web 应用的启动方式（测试、命令行）也检查。 */
    @Bean
    public SmartInitializingSingleton sdpLoginAuthenticatorCheck(ObjectProvider<LoginAuthenticator> authenticator,
            Environment environment) {
        return () -> {
            if (authenticator.getIfAvailable() == null) {
                throw new AccessConfigurationException(
                        "应用 " + environment.getProperty("spring.application.name")
                                + " 有页面接口，但是没有配置登录态从哪里来，所有页面接口都没法判断是谁在用",
                        "配置身份端口 sdp.ports.identity.provider（环境变量 SDP_PORTS_IDENTITY_PROVIDER）："
                                + "stub 是本地替身，huodaizi 是真实的货袋子登录。这一项没有默认值。");
            }
        };
    }

    /** 有页面接口的应用必须能写审计库：身份和权限上的事不能只留在应用日志里。 */
    @Bean
    public SmartInitializingSingleton sdpSecurityAuditCheck(ObjectProvider<AuditLogger> auditLogger,
            Environment environment) {
        return () -> {
            if (auditLogger.getIfAvailable() == null) {
                throw new AccessConfigurationException(
                        "应用 " + environment.getProperty("spring.application.name")
                                + " 有页面接口，但是没有审计组件（AuditLogger），登录、切换身份、被拒绝的访问没法写进审计库",
                        "引用 sdp-audit 模块，并配置审计库的数据源（sdp.datasource.audit.*）。");
            }
        };
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    static class WebConfiguration implements WebMvcConfigurer {

        private final ObjectProvider<AccessInterceptor> interceptor;

        WebConfiguration(ObjectProvider<AccessInterceptor> interceptor) {
            this.interceptor = interceptor;
        }

        @Bean
        @ConditionalOnMissingBean
        CrossSiteRequestGuard sdpCrossSiteRequestGuard(Environment environment) {
            List<String> trusted = Binder.get(environment)
                    .bind("sdp.auth.trusted-origins", Bindable.listOf(String.class)).orElse(List.of());
            return new CrossSiteRequestGuard(trusted);
        }

        @Bean
        AccessInterceptor sdpAccessInterceptor(ObjectProvider<LoginAuthenticator> authenticator,
                LoginSessions loginSessions, CrossSiteRequestGuard crossSiteGuard, SecurityEventPublisher events) {
            return new AccessInterceptor(authenticator, loginSessions, crossSiteGuard, events);
        }

        @Bean
        AccessDeclarationValidator sdpAccessDeclarationValidator(Environment environment,
                ObjectProvider<RequestMappingHandlerMapping> handlerMappings) {
            SdpApp app = SdpApp.fromArtifactId(environment.getProperty("spring.application.name"));
            return new AccessDeclarationValidator(app, handlerMappings);
        }

        @Override
        public void addInterceptors(InterceptorRegistry registry) {
            registry.addInterceptor(interceptor.getObject()).order(Ordered.HIGHEST_PRECEDENCE);
        }

        @Override
        public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
            resolvers.add(new LoginSessionArgumentResolver());
        }
    }
}
