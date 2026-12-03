package com.sdp.ports.config;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.banktransfer.BankTransferReconciliationPort;
import com.sdp.ports.banktransfer.NotProvidedBankTransferReconciliationPort;
import com.sdp.ports.banktransfer.ReceiptMatch;
import com.sdp.ports.banktransfer.SubmitTransferClaimCommand;
import com.sdp.ports.banktransfer.stub.StubBankTransferReconciliationPort;
import com.sdp.ports.certification.CertificationStatus;
import com.sdp.ports.certification.EnterpriseCertificationPort;
import com.sdp.ports.certification.stub.StubEnterpriseCertificationPort;
import com.sdp.ports.invite.InviteKind;
import com.sdp.ports.invite.InviteRegistrationPort;
import com.sdp.ports.invite.NotProvidedInviteRegistrationPort;
import com.sdp.ports.invite.RegisterInviteCommand;
import com.sdp.ports.notification.NotificationCapabilities;
import com.sdp.ports.notification.NotificationChannel;
import com.sdp.ports.notification.NotificationChannelPort;
import com.sdp.ports.payment.CreatePaymentCommand;
import com.sdp.ports.payment.PaymentCashierPort;
import com.sdp.ports.payment.PaymentCloseReason;
import com.sdp.ports.payment.PaymentRecord;
import com.sdp.ports.payment.PaymentStatus;
import com.sdp.ports.payment.RefundCommand;
import com.sdp.ports.payment.RefundRecord;
import com.sdp.ports.payment.stub.StubPaymentCashierPort;
import com.sdp.ports.signature.CreateSigningTaskCommand;
import com.sdp.ports.signature.ElectronicSignaturePort;
import com.sdp.ports.signature.NotProvidedElectronicSignaturePort;
import com.sdp.ports.signature.SigningDocument;
import com.sdp.ports.signature.SigningStatus;
import com.sdp.ports.signature.SigningTask;
import com.sdp.ports.storage.ObjectStoragePort;
import com.sdp.ports.storage.PutObjectCommand;
import com.sdp.ports.storage.StorageCategory;
import com.sdp.ports.support.InboundNotification;
import com.sdp.ports.support.LocalStub;
import com.sdp.ports.support.MutableClock;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.SystemEnvironmentPropertySource;

/**
 * 端口的配置切换：不配置不登记；配置成 stub 才有替身；配置成 huodaizi 而真的实现不存在时启动失败、不退回替身。
 */
class SdpPortsAutoConfigurationTest {

    @TempDir
    Path tempDir;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(SdpPortsAutoConfiguration.class));

    /** 账号与登录端口的替身必须配置签名密钥（没有默认值），这里给一个只在测试里用的。 */
    static final String STUB_SIGNING_KEY = "sdp.ports.identity.stub.signing-key="
            + java.util.Base64.getEncoder().encodeToString("only-for-tests-0123456789abcdef!".getBytes());

    private ApplicationContextRunner withStub(PortKind kind) {
        return runner.withPropertyValues(kind.providerProperty() + "=stub",
                "sdp.ports.object-storage.stub.directory=" + tempDir, STUB_SIGNING_KEY);
    }

    private static PortConfigurationException portFailure(AssertableApplicationContext context) {
        assertThat(context).hasFailed();
        Throwable failure = context.getStartupFailure();
        while (failure != null && !(failure instanceof PortConfigurationException)) {
            failure = failure.getCause();
        }
        assertThat(failure).as("启动失败的原因应当是端口配置错误").isNotNull();
        return (PortConfigurationException) failure;
    }

    // ---------- 不配置 ----------

    @Test
    void 什么都不配置时应用正常启动_不登记任何端口实现_更没有替身() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            for (PortKind kind : PortKind.values()) {
                assertThat(context.getBeanNamesForType(kind.portType())).as(kind.displayName()).isEmpty();
            }
            assertThat(context.getBeansOfType(LocalStub.class)).isEmpty();
        });
    }

    @ParameterizedTest
    @EnumSource(PortKind.class)
    void 配置项是空白时等于没有配置(PortKind kind) {
        runner.withPropertyValues(kind.providerProperty() + "=  ").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBeanNamesForType(kind.portType())).isEmpty();
        });
    }

    // ---------- stub ----------

    @ParameterizedTest
    @EnumSource(PortKind.class)
    void 明确配置成stub时登记本地替身_只登记这一个端口(PortKind kind) {
        withStub(kind).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(kind.portType());
            assertThat(context.getBean(kind.portType())).isInstanceOf(LocalStub.class);
            assertThat(context.getBeansOfType(LocalStub.class)).hasSize(1);
            for (PortKind other : PortKind.values()) {
                if (other != kind) {
                    assertThat(context.getBeanNamesForType(other.portType())).as(other.displayName()).isEmpty();
                }
            }
        });
    }

    @Test
    void 配置值不分大小写_首尾空白不算() {
        runner.withPropertyValues("sdp.ports.payment.provider= STUB ").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(PaymentCashierPort.class);
        });
    }

    @Test
    void 环境变量的写法也认() {
        runner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("test-systemEnvironment",
                                Map.of("SDP_PORTS_BANKTRANSFER_PROVIDER", "stub",
                                        "SDP_PORTS_INVITEREGISTRATION_PROVIDER", "none"))))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(BankTransferReconciliationPort.class)).isInstanceOf(LocalStub.class);
                    assertThat(context.getBean(InviteRegistrationPort.class))
                            .isInstanceOf(NotProvidedInviteRegistrationPort.class);
                });
    }

    @Test
    void 所有端口可以同时配置成stub() {
        String[] properties = Stream.concat(
                Stream.of(PortKind.values()).map(kind -> kind.providerProperty() + "=stub"),
                Stream.of("sdp.ports.object-storage.stub.directory=" + tempDir, STUB_SIGNING_KEY))
                .toArray(String[]::new);

        runner.withPropertyValues(properties).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBeansOfType(LocalStub.class)).hasSize(PortKind.values().length);
        });
    }

    // ---------- huodaizi：真的实现还不存在 ----------

    @ParameterizedTest
    @EnumSource(PortKind.class)
    void 配置成huodaizi而真的实现不存在时启动失败_提示明确_不退回替身(PortKind kind) {
        runner.withPropertyValues(kind.providerProperty() + "=huodaizi").run(context -> {
            PortConfigurationException failure = portFailure(context);
            assertThat(failure.getMessage()).contains(kind.providerProperty() + "=huodaizi")
                    .contains(kind.displayName()).contains("货袋子适配实现还没有接入").contains("不会退回本地替身");
            assertThat(failure.action()).contains(kind.providerProperty() + "=stub");
        });
    }

    @Test
    void 一个端口配置成huodaizi失败时_别的端口配置成stub也救不了() {
        runner.withPropertyValues("sdp.ports.payment.provider=huodaizi", "sdp.ports.invoice.provider=stub")
                .run(context -> assertThat(portFailure(context).getMessage())
                        .contains("sdp.ports.payment.provider=huodaizi"));
    }

    @Test
    void 配置成huodaizi并且容器里有真的实现时正常启动_用的是真的实现() {
        runner.withPropertyValues("sdp.ports.payment.provider=huodaizi")
                .withUserConfiguration(RealPaymentConfiguration.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(PaymentCashierPort.class);
                    assertThat(context.getBean(PaymentCashierPort.class)).isInstanceOf(FakeRealPaymentPort.class)
                            .isNotInstanceOf(LocalStub.class);
                });
    }

    // ---------- 值写错 ----------

    @ParameterizedTest
    @ValueSource(strings = {"mock", "local", "true", "default", "stub,huodaizi", "real"})
    void 认不出来的配置值让启动失败_不去猜(String value) {
        runner.withPropertyValues("sdp.ports.payment.provider=" + value).run(context -> {
            PortConfigurationException failure = portFailure(context);
            assertThat(failure.getMessage()).contains("sdp.ports.payment.provider").contains(value)
                    .contains("stub、huodaizi");
            assertThat(failure.getMessage()).doesNotContain("none");
        });
    }

    @ParameterizedTest
    @EnumSource(value = PortKind.class,
            names = {"ENTERPRISE_CERTIFICATION", "PAYMENT", "INVOICE", "NOTIFICATION", "OBJECT_STORAGE",
                    "IDENTITY"})
    void 不允许兜底的端口配置成none时启动失败(PortKind kind) {
        assertThat(kind.noneAllowed()).isFalse();
        runner.withPropertyValues(kind.providerProperty() + "=none").run(context ->
                assertThat(portFailure(context).getMessage()).contains(kind.providerProperty()).contains("none"));
    }

    // ---------- none：货袋子不提供 ----------

    @Test
    void 对公转账核销配置成none时登记不提供的实现_它不是替身() {
        runner.withPropertyValues("sdp.ports.bank-transfer.provider=none").run(context -> {
            assertThat(context).hasNotFailed();
            BankTransferReconciliationPort port = context.getBean(BankTransferReconciliationPort.class);
            assertThat(port).isInstanceOf(NotProvidedBankTransferReconciliationPort.class);
            assertThat(port.availability()).isEqualTo(PortAvailability.NOT_PROVIDED);
            assertThat(context.getBeansOfType(LocalStub.class)).isEmpty();
        });
    }

    @Test
    void 电子签约配置成none时登记不提供的实现_它不是替身() {
        runner.withPropertyValues("sdp.ports.signature.provider=none").run(context -> {
            assertThat(context).hasNotFailed();
            ElectronicSignaturePort port = context.getBean(ElectronicSignaturePort.class);
            assertThat(port).isInstanceOf(NotProvidedElectronicSignaturePort.class);
            assertThat(port.availability()).isEqualTo(PortAvailability.NOT_PROVIDED);
            assertThat(context.getBeansOfType(LocalStub.class)).isEmpty();
        });
    }

    @Test
    void 邀请注册配置成none时登记不提供的实现_它不是替身() {
        runner.withPropertyValues("sdp.ports.invite-registration.provider=none").run(context -> {
            assertThat(context).hasNotFailed();
            InviteRegistrationPort port = context.getBean(InviteRegistrationPort.class);
            assertThat(port).isInstanceOf(NotProvidedInviteRegistrationPort.class);
            assertThat(port.availability()).isEqualTo(PortAvailability.NOT_PROVIDED);
            assertThat(context.getBeansOfType(LocalStub.class)).isEmpty();
        });
    }

    // ---------- 替身不能悄悄生效 ----------

    @Test
    void 没有配置却有人手工登记了替身时启动失败() {
        runner.withUserConfiguration(SmuggledStubConfiguration.class).run(context -> {
            PortConfigurationException failure = portFailure(context);
            assertThat(failure.getMessage()).contains("本地替身").contains("sdp.ports.payment.provider")
                    .contains("不允许在没有明确配置的情况下生效");
        });
    }

    @Test
    void 手工登记的替身藏在接口类型后面也会被发现_启动失败() {
        runner.withUserConfiguration(SmuggledStubBehindInterfaceConfiguration.class).run(context ->
                assertThat(portFailure(context).getMessage()).contains("本地替身")
                        .contains("sdp.ports.payment.provider"));
    }

    @Test
    void 配置成huodaizi却手工登记了替身时启动失败_替身不能冒充真的实现() {
        runner.withPropertyValues("sdp.ports.payment.provider=huodaizi")
                .withUserConfiguration(SmuggledStubConfiguration.class)
                .run(context -> assertThat(portFailure(context).getMessage()).contains("本地替身"));
        runner.withPropertyValues("sdp.ports.payment.provider=huodaizi")
                .withUserConfiguration(SmuggledStubBehindInterfaceConfiguration.class)
                .run(context -> assertThat(portFailure(context).getMessage()).contains("本地替身"));
    }

    @Test
    void 配置成none却手工登记了替身时启动失败() {
        runner.withPropertyValues("sdp.ports.payment.provider=stub", "sdp.ports.bank-transfer.provider=none")
                .withUserConfiguration(SmuggledBankTransferStubConfiguration.class)
                .run(context -> assertThat(portFailure(context).getMessage())
                        .contains("sdp.ports.bank-transfer.provider"));
    }

    // ---------- 替身的选项 ----------

    @Test
    void 替身用容器里的时钟_没有就用系统时钟() {
        MutableClock clock = MutableClock.atFixedStart();
        runner.withPropertyValues("sdp.ports.payment.provider=stub").withBean(Clock.class, () -> clock)
                .run(context -> {
                    PaymentCashierPort port = context.getBean(PaymentCashierPort.class);
                    PaymentRecord created = port.createPayment(CreatePaymentCommand.withoutDeduction("k1", "ORD-1",
                            1001L, new BigDecimal("100.00"), "数据服务订单", clock.instant().plusSeconds(60)));
                    assertThat(created.createdAt()).isEqualTo(clock.instant());

                    clock.advance(Duration.ofSeconds(61));

                    PaymentRecord expired = port.queryPayment(created.paymentId());
                    assertThat(expired.status()).isEqualTo(PaymentStatus.CLOSED);
                    assertThat(expired.closeReason()).isEqualTo(PaymentCloseReason.EXPIRED);
                });
        runner.withPropertyValues("sdp.ports.payment.provider=stub").run(context -> {
            PaymentRecord created = context.getBean(PaymentCashierPort.class).createPayment(
                    CreatePaymentCommand.withoutDeduction("k1", "ORD-1", 1001L, new BigDecimal("100.00"),
                            "数据服务订单", Clock.systemUTC().instant().plusSeconds(600)));
            assertThat(created.status()).isEqualTo(PaymentStatus.PENDING);
        });
    }

    @Test
    void 支付替身默认不自动结算_收银台地址默认不可解析_都可以配置() {
        CreatePaymentCommand command = CreatePaymentCommand.withoutDeduction("k1", "ORD-1", 1001L,
                new BigDecimal("100.00"), "数据服务订单", Clock.systemUTC().instant().plusSeconds(600));

        runner.withPropertyValues("sdp.ports.payment.provider=stub").run(context -> {
            PaymentCashierPort port = context.getBean(PaymentCashierPort.class);
            PaymentRecord created = port.createPayment(command);
            assertThat(created.cashierUrl().getHost()).isEqualTo("stub.invalid");
            assertThat(port.queryPayment(created.paymentId()).status()).isEqualTo(PaymentStatus.PENDING);
        });
        runner.withPropertyValues("sdp.ports.payment.provider=stub", "sdp.ports.payment.stub.auto-settle=true",
                "sdp.ports.payment.stub.cashier-base-url=http://localhost:5173/stub-cashier").run(context -> {
            PaymentCashierPort port = context.getBean(PaymentCashierPort.class);
            PaymentRecord created = port.createPayment(command);
            assertThat(created.cashierUrl().toString()).startsWith("http://localhost:5173/stub-cashier");
            assertThat(port.queryPayment(created.paymentId()).status()).isEqualTo(PaymentStatus.PAID);
        });
    }

    @Test
    void 对公核销替身默认自动到账_可以关掉() {
        SubmitTransferClaimCommand command = new SubmitTransferClaimCommand("k1", "ORD-1", 1001L, "某公司",
                new BigDecimal("5000.00"), "voucher/1001/ORD-1.pdf");

        runner.withPropertyValues("sdp.ports.bank-transfer.provider=stub").run(context ->
                assertThat(context.getBean(BankTransferReconciliationPort.class).submitClaim(command).match())
                        .isEqualTo(ReceiptMatch.MATCHED));
        runner.withPropertyValues("sdp.ports.bank-transfer.provider=stub",
                "sdp.ports.bank-transfer.stub.auto-receipt=false").run(context ->
                assertThat(context.getBean(BankTransferReconciliationPort.class).submitClaim(command).match())
                        .isEqualTo(ReceiptMatch.RECEIPT_NOT_FOUND));
    }

    @Test
    void 签约替身默认不自动签署_可以打开() {
        runner.withPropertyValues("sdp.ports.signature.provider=stub", "sdp.ports.signature.stub.auto-sign=true",
                "sdp.ports.signature.stub.sign-base-url=http://localhost:5173/stub-sign").run(context -> {
            ElectronicSignaturePort port = context.getBean(ElectronicSignaturePort.class);
            SigningTask task = port.createSigningTask(new CreateSigningTaskCommand("k1", "AGR-1",
                    "DATA_AUTHORIZATION_AGREEMENT", "V1.0",
                    new SigningDocument("a.pdf", "正文".getBytes(StandardCharsets.UTF_8)), 2001L, 3001L,
                    Clock.systemUTC().instant().plusSeconds(600)));
            assertThat(task.signUrl().toString()).startsWith("http://localhost:5173/stub-sign");
            assertThat(port.query(task.signingId()).status()).isEqualTo(SigningStatus.SIGNED);
        });
    }

    @Test
    void 通知替身的默认能力_以及关掉向未注册手机号发短信() {
        runner.withPropertyValues("sdp.ports.notification.provider=stub").run(context -> {
            NotificationCapabilities capabilities = context.getBean(NotificationChannelPort.class).capabilities();
            assertThat(capabilities.channels()).containsExactlyInAnyOrder(NotificationChannel.SMS,
                    NotificationChannel.EMAIL, NotificationChannel.WECHAT);
            assertThat(capabilities.smsToUnregisteredMobile()).isTrue();
            assertThat(capabilities.emailToUnregisteredAddress()).isTrue();
        });
        runner.withPropertyValues("sdp.ports.notification.provider=stub",
                "sdp.ports.notification.stub.sms-to-unregistered=false",
                "sdp.ports.notification.stub.supported-channels=SMS,IN_APP").run(context -> {
            NotificationCapabilities capabilities = context.getBean(NotificationChannelPort.class).capabilities();
            assertThat(capabilities.channels()).containsExactlyInAnyOrder(NotificationChannel.SMS,
                    NotificationChannel.IN_APP);
            assertThat(capabilities.smsToUnregisteredMobile()).isFalse();
            assertThat(capabilities.emailToUnregisteredAddress()).isFalse();
        });
    }

    @Test
    void 企业认证替身默认没有任何企业_配置里列出的企业才查得到() {
        runner.withPropertyValues("sdp.ports.enterprise-certification.provider=stub").run(context -> {
            EnterpriseCertificationPort port = context.getBean(EnterpriseCertificationPort.class);
            assertThat(port.findByEnterpriseId(1001L)).isEmpty();
            assertFailsWith(PortErrorCode.ENTERPRISE_NOT_CERTIFIED, () -> port.requireCertified(1001L));
        });
        runner.withPropertyValues("sdp.ports.enterprise-certification.provider=stub",
                "sdp.ports.enterprise-certification.stub.enterprises[0].enterprise-id=1001",
                "sdp.ports.enterprise-certification.stub.enterprises[0].name=华东某钢厂有限公司",
                "sdp.ports.enterprise-certification.stub.enterprises[0].credit-code=91310000MA1K4AAA0A",
                "sdp.ports.enterprise-certification.stub.enterprises[1].enterprise-id=1002",
                "sdp.ports.enterprise-certification.stub.enterprises[1].name=审核中的企业",
                "sdp.ports.enterprise-certification.stub.enterprises[1].credit-code=91310000MA1K4BBB0B",
                "sdp.ports.enterprise-certification.stub.enterprises[1].business-scope=金属材料销售；钢材加工配送",
                "sdp.ports.enterprise-certification.stub.enterprises[1].status=IN_REVIEW").run(context -> {
            EnterpriseCertificationPort port = context.getBean(EnterpriseCertificationPort.class);
            assertThat(port.requireCertified(1001L).enterpriseName()).isEqualTo("华东某钢厂有限公司");
            // 经营范围：配置里没有给的用替身的示例文字，给了的用给的
            assertThat(port.requireCertified(1001L).businessScope())
                    .isEqualTo(StubEnterpriseCertificationPort.STUB_BUSINESS_SCOPE);
            assertThat(port.findByEnterpriseId(1002L).orElseThrow().businessScope())
                    .isEqualTo("金属材料销售；钢材加工配送");
            assertThat(port.findByEnterpriseId(1002L).orElseThrow().status())
                    .isEqualTo(CertificationStatus.IN_REVIEW);
            assertThat(port.findByEnterpriseId(1003L)).isEmpty();
        });
    }

    @Test
    void 对象存储替身把文件放在配置的目录里() {
        withStub(PortKind.OBJECT_STORAGE).run(context -> {
            context.getBean(ObjectStoragePort.class).put(
                    new PutObjectCommand("export/1001/task-1.csv", StorageCategory.EXPORT_FILE, "text/csv", null),
                    new ByteArrayInputStream("内容".getBytes(StandardCharsets.UTF_8)));

            try (Stream<Path> walk = Files.walk(tempDir)) {
                List<Path> files = walk.filter(Files::isRegularFile).toList();
                assertThat(files).hasSize(2);
            }
        });
    }

    @Test
    void 邀请注册替身的注册入口地址可以配置() {
        runner.withPropertyValues("sdp.ports.invite-registration.provider=stub",
                "sdp.ports.invite-registration.stub.registration-base-url=http://localhost:5173/register")
                .run(context -> assertThat(context.getBean(InviteRegistrationPort.class).registerInvite(
                                new RegisterInviteCommand("k1", "tok-123456", InviteKind.EXCLUSIVE_LINK,
                                        Clock.systemUTC().instant().plusSeconds(600)))
                        .registrationUrl().toString())
                        .isEqualTo("http://localhost:5173/register?invite=tok-123456"));
    }

    // ---------- 测试用的配置 ----------

    @Configuration(proxyBeanMethods = false)
    static class SmuggledStubConfiguration {

        @Bean
        StubPaymentCashierPort smuggledPaymentStub() {
            return new StubPaymentCashierPort(Clock.systemUTC());
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class SmuggledStubBehindInterfaceConfiguration {

        @Bean
        PaymentCashierPort smuggledPaymentStub() {
            return new StubPaymentCashierPort(Clock.systemUTC());
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class SmuggledBankTransferStubConfiguration {

        @Bean
        BankTransferReconciliationPort smuggledBankTransferStub() {
            return new StubBankTransferReconciliationPort(Clock.systemUTC());
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class RealPaymentConfiguration {

        @Bean
        PaymentCashierPort realPaymentPort() {
            return new FakeRealPaymentPort();
        }
    }

    /** 假装是真的货袋子适配实现：不是替身。 */
    static class FakeRealPaymentPort implements PaymentCashierPort {

        @Override
        public PaymentRecord createPayment(CreatePaymentCommand command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PaymentRecord queryPayment(String paymentId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<PaymentRecord> listPaymentsOfOrder(String orderNo) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PaymentRecord closePayment(String paymentId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PaymentRecord handlePaymentNotification(InboundNotification notification) {
            throw new UnsupportedOperationException();
        }

        @Override
        public RefundRecord refund(RefundCommand command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public RefundRecord queryRefund(String refundId) {
            throw new UnsupportedOperationException();
        }
    }
}
