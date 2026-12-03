package com.sdp.ports.config;

import com.sdp.ports.banktransfer.NotProvidedBankTransferReconciliationPort;
import com.sdp.ports.banktransfer.stub.StubBankTransferReconciliationPort;
import com.sdp.common.app.ConditionalOnPageApp;
import com.sdp.common.auth.LoginSessions;
import com.sdp.common.auth.event.SecurityEventPublisher;
import com.sdp.ports.certification.stub.StubEnterpriseCertificationPort;
import com.sdp.ports.identity.IdentityLoginAuthenticator;
import com.sdp.ports.identity.IdentityPort;
import com.sdp.ports.identity.stub.StubIdentityPort;
import com.sdp.ports.identity.stub.StubLoginController;
import com.sdp.ports.identity.stub.StubLoginCookie;
import com.sdp.ports.invite.NotProvidedInviteRegistrationPort;
import com.sdp.ports.invite.stub.StubInviteRegistrationPort;
import com.sdp.ports.invoice.stub.StubInvoicePort;
import com.sdp.ports.notification.NotificationCapabilities;
import com.sdp.ports.notification.stub.StubNotificationChannelPort;
import com.sdp.ports.payment.stub.StubPaymentCashierPort;
import com.sdp.ports.signature.NotProvidedElectronicSignaturePort;
import com.sdp.ports.signature.stub.StubElectronicSignaturePort;
import com.sdp.ports.storage.stub.StubObjectStoragePort;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Base64;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * 各应用引入 sdp-ports 就自动生效：按配置登记每个端口的实现，并在启动时检查配置。
 *
 * <p>每个端口用 {@code sdp.ports.端口名.provider} 选实现，<b>没有默认值</b>：
 * <ul>
 *   <li>不配置：不登记任何实现。应用不用这个端口就什么都不用配。</li>
 *   <li>{@code stub}：登记本地替身。只用于开发和测试。</li>
 *   <li>{@code huodaizi}：真的货袋子适配实现。现在还没有，配置了启动就失败，不会退回替身。</li>
 *   <li>{@code none}：货袋子不提供这项能力，业务走兜底流程。只有对公转账核销、电子签约、邀请注册可以这样配。</li>
 * </ul>
 * 替身的 {@code @Bean} 方法故意声明成替身的具体类型，这样 {@link PortProviderValidator} 在创建对象之前就能认出替身。
 *
 * <p>替身用的时钟：容器里正好有一个 {@link Clock} 就用它，否则用 UTC 系统时钟。端口只用时刻，不看时区。
 */
@AutoConfiguration
@EnableConfigurationProperties(SdpPortsProperties.class)
public class SdpPortsAutoConfiguration {

    @Bean
    static PortProviderValidator sdpPortProviderValidator(Environment environment) {
        return new PortProviderValidator(environment);
    }

    @Bean
    @ConditionalOnPortProvider(port = PortKind.ENTERPRISE_CERTIFICATION, provider = PortProvider.STUB)
    StubEnterpriseCertificationPort sdpStubEnterpriseCertificationPort(ObjectProvider<Clock> clock,
                                                                        SdpPortsProperties properties) {
        StubEnterpriseCertificationPort stub = new StubEnterpriseCertificationPort(clockOf(clock));
        for (SdpPortsProperties.EnterpriseCertification.Enterprise enterprise
                : properties.getEnterpriseCertification().getStub().getEnterprises()) {
            if (enterprise.getBusinessScope() == null || enterprise.getBusinessScope().isBlank()) {
                stub.register(enterprise.getEnterpriseId(), enterprise.getName(), enterprise.getCreditCode(),
                        enterprise.getStatus());
            } else {
                stub.register(enterprise.getEnterpriseId(), enterprise.getName(), enterprise.getCreditCode(),
                        enterprise.getStatus(), enterprise.getBusinessScope());
            }
        }
        return stub;
    }

    @Bean
    @ConditionalOnPortProvider(port = PortKind.PAYMENT, provider = PortProvider.STUB)
    StubPaymentCashierPort sdpStubPaymentCashierPort(ObjectProvider<Clock> clock, SdpPortsProperties properties) {
        SdpPortsProperties.Payment.Stub stub = properties.getPayment().getStub();
        return new StubPaymentCashierPort(clockOf(clock), stub.isAutoSettle(), stub.getCashierBaseUrl());
    }

    @Bean
    @ConditionalOnPortProvider(port = PortKind.BANK_TRANSFER, provider = PortProvider.STUB)
    StubBankTransferReconciliationPort sdpStubBankTransferReconciliationPort(ObjectProvider<Clock> clock,
                                                                              SdpPortsProperties properties) {
        return new StubBankTransferReconciliationPort(clockOf(clock),
                properties.getBankTransfer().getStub().isAutoReceipt());
    }

    @Bean
    @ConditionalOnPortProvider(port = PortKind.BANK_TRANSFER, provider = PortProvider.NONE)
    NotProvidedBankTransferReconciliationPort sdpNotProvidedBankTransferReconciliationPort() {
        return new NotProvidedBankTransferReconciliationPort();
    }

    @Bean
    @ConditionalOnPortProvider(port = PortKind.INVOICE, provider = PortProvider.STUB)
    StubInvoicePort sdpStubInvoicePort(ObjectProvider<Clock> clock) {
        return new StubInvoicePort(clockOf(clock));
    }

    @Bean
    @ConditionalOnPortProvider(port = PortKind.SIGNATURE, provider = PortProvider.STUB)
    StubElectronicSignaturePort sdpStubElectronicSignaturePort(ObjectProvider<Clock> clock,
                                                                SdpPortsProperties properties) {
        SdpPortsProperties.Signature.Stub stub = properties.getSignature().getStub();
        return new StubElectronicSignaturePort(clockOf(clock), stub.isAutoSign(), stub.getSignBaseUrl());
    }

    @Bean
    @ConditionalOnPortProvider(port = PortKind.SIGNATURE, provider = PortProvider.NONE)
    NotProvidedElectronicSignaturePort sdpNotProvidedElectronicSignaturePort() {
        return new NotProvidedElectronicSignaturePort();
    }

    @Bean
    @ConditionalOnPortProvider(port = PortKind.NOTIFICATION, provider = PortProvider.STUB)
    StubNotificationChannelPort sdpStubNotificationChannelPort(ObjectProvider<Clock> clock,
                                                                SdpPortsProperties properties) {
        SdpPortsProperties.Notification.Stub stub = properties.getNotification().getStub();
        NotificationCapabilities capabilities = new NotificationCapabilities(stub.getSupportedChannels(),
                stub.isSmsToUnregistered(), stub.isEmailToUnregistered());
        return new StubNotificationChannelPort(clockOf(clock), capabilities, stub.getRateLimitMax(),
                stub.getRateLimitWindow());
    }

    @Bean
    @ConditionalOnPortProvider(port = PortKind.OBJECT_STORAGE, provider = PortProvider.STUB)
    StubObjectStoragePort sdpStubObjectStoragePort(ObjectProvider<Clock> clock, SdpPortsProperties properties) {
        String directory = properties.getObjectStorage().getStub().getDirectory();
        Path path = directory == null || directory.isBlank()
                ? Path.of(System.getProperty("java.io.tmpdir"), "sdp-stub-object-storage")
                : Path.of(directory.trim());
        return new StubObjectStoragePort(clockOf(clock), path);
    }

    @Bean
    @ConditionalOnPortProvider(port = PortKind.INVITE_REGISTRATION, provider = PortProvider.STUB)
    StubInviteRegistrationPort sdpStubInviteRegistrationPort(ObjectProvider<Clock> clock,
                                                              SdpPortsProperties properties) {
        return new StubInviteRegistrationPort(clockOf(clock),
                properties.getInviteRegistration().getStub().getRegistrationBaseUrl());
    }

    @Bean
    @ConditionalOnPortProvider(port = PortKind.INVITE_REGISTRATION, provider = PortProvider.NONE)
    NotProvidedInviteRegistrationPort sdpNotProvidedInviteRegistrationPort() {
        return new NotProvidedInviteRegistrationPort();
    }

    @Bean
    @ConditionalOnPortProvider(port = PortKind.IDENTITY, provider = PortProvider.STUB)
    StubIdentityPort sdpStubIdentityPort(ObjectProvider<Clock> clock, SdpPortsProperties properties) {
        SdpPortsProperties.Identity.Stub stub = properties.getIdentity().getStub();
        return new StubIdentityPort(new StubLoginCookie(stubSigningKey(stub.getSigningKey()), stub.getSessionTtl(),
                clockOf(clock)));
    }

    /** 替身的登录页。只在有页面接口的应用里登记：别的应用没有登录检查，登录页上的自检接口在那里没有人把关。 */
    @Bean
    @ConditionalOnPortProvider(port = PortKind.IDENTITY, provider = PortProvider.STUB)
    @ConditionalOnPageApp
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    StubLoginController sdpStubLoginController(StubIdentityPort identityPort, SdpPortsProperties properties,
                                               ObjectProvider<SecurityEventPublisher> events,
                                               ObjectProvider<LoginSessions> loginSessions) {
        return new StubLoginController(identityPort, properties.getIdentity().getStub().isCookieSecure(),
                events.getIfAvailable(), loginSessions.getIfAvailable());
    }

    /** 配置了身份端口（不论哪种实现）就登记：页面接口的登录检查通过它调端口。 */
    @Bean
    @ConditionalOnIdentityConfigured
    IdentityLoginAuthenticator sdpIdentityLoginAuthenticator(ObjectProvider<IdentityPort> identityPort,
                                                             ObjectProvider<SecurityEventPublisher> events) {
        return new IdentityLoginAuthenticator(identityPort, events);
    }

    private static byte[] stubSigningKey(String configured) {
        String property = "sdp.ports.identity.stub.signing-key";
        String action = "配置 " + property + "（环境变量 SDP_PORTS_IDENTITY_STUB_SIGNINGKEY）：Base64 编码，解码后至少 "
                + StubLoginCookie.MIN_KEY_BYTES + " 字节，可以用 openssl rand -base64 32 生成。"
                + "三个有页面接口的应用要配同一个值。这一项没有默认值。";
        if (configured == null || configured.isBlank()) {
            throw new PortConfigurationException(
                    "账号与登录端口用的是本地替身，但没有配置替身登录 Cookie 的签名密钥（" + property + "）。", action);
        }
        byte[] key;
        try {
            key = Base64.getDecoder().decode(configured.trim());
        } catch (IllegalArgumentException e) {
            throw new PortConfigurationException(property + " 不是合法的 Base64。", action);
        }
        if (key.length < StubLoginCookie.MIN_KEY_BYTES) {
            throw new PortConfigurationException(
                    property + " 解码后只有 " + key.length + " 字节，太短。", action);
        }
        return key;
    }

    private static Clock clockOf(ObjectProvider<Clock> clock) {
        return clock.getIfUnique(Clock::systemUTC);
    }
}
