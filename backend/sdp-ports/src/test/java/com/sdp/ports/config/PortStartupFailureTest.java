package com.sdp.ports.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.ports.banktransfer.BankTransferReconciliationPort;
import com.sdp.ports.payment.PaymentCashierPort;
import java.time.Clock;
import java.util.List;
import org.apache.commons.logging.LogFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.diagnostics.FailureAnalyzer;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.SpringFactoriesLoader;

/**
 * 真的用 SpringApplication 启动一遍：端口配置不对时启动失败，并且启动日志里有看得懂的说明和改法。
 */
@ExtendWith(OutputCaptureExtension.class)
class PortStartupFailureTest {

    private static ConfigurableApplicationContext start(Class<?> source, String... properties) {
        return new SpringApplicationBuilder(source).web(WebApplicationType.NONE).bannerMode(Banner.Mode.OFF)
                .properties(properties).run();
    }

    @Test
    void 自动配置和启动失败说明都登记在类路径上() {
        List<String> autoConfigurations =
                ImportCandidates.load(AutoConfiguration.class, getClass().getClassLoader()).getCandidates();
        List<FailureAnalyzer> analyzers = SpringFactoriesLoader.forDefaultResourceLocation(getClass().getClassLoader())
                .load(FailureAnalyzer.class, SpringFactoriesLoader.FailureHandler.logging(
                        LogFactory.getLog(getClass())));

        assertThat(autoConfigurations).contains(SdpPortsAutoConfiguration.class.getName());
        assertThat(analyzers).hasAtLeastOneElementOfType(PortConfigurationFailureAnalyzer.class)
                .hasAtLeastOneElementOfType(MissingPortFailureAnalyzer.class);
    }

    @Test
    void 不用端口的应用什么都不配置就能启动() {
        try (ConfigurableApplicationContext context = start(AppWithoutPorts.class)) {
            assertThat(context.isActive()).isTrue();
            assertThat(context.getBeanNamesForType(PaymentCashierPort.class)).isEmpty();
        }
    }

    @Test
    void 配置成huodaizi时应用启动失败_启动日志写明原因和改法(CapturedOutput output) {
        assertThatThrownBy(() -> start(AppWithoutPorts.class, "sdp.ports.payment.provider=huodaizi"))
                .isInstanceOf(PortConfigurationException.class);

        assertThat(output).contains("APPLICATION FAILED TO START")
                .contains("sdp.ports.payment.provider=huodaizi")
                .contains("货袋子适配实现还没有接入")
                .contains("应用不会退回本地替身")
                .contains("sdp.ports.payment.provider=stub");
    }

    @Test
    void 配置值写错时应用启动失败_启动日志列出可以用的值(CapturedOutput output) {
        assertThatThrownBy(() -> start(AppWithoutPorts.class, "sdp.ports.bank-transfer.provider=mock"))
                .isInstanceOf(PortConfigurationException.class);

        assertThat(output).contains("APPLICATION FAILED TO START")
                .contains("sdp.ports.bank-transfer.provider")
                .contains("stub、huodaizi、none");
    }

    @Test
    void 业务代码要用端口却没有配置时启动失败_启动日志提示去配置provider_替身不会自动补上(CapturedOutput output) {
        assertThatThrownBy(() -> start(AppUsingPayment.class))
                .hasRootCauseInstanceOf(NoSuchBeanDefinitionException.class);

        assertThat(output).contains("APPLICATION FAILED TO START")
                .contains("支付收银端口")
                .contains("本地替身不会自动生效")
                .contains("sdp.ports.payment.provider");
    }

    @Test
    void 业务代码要用端口并且明确配置了stub时正常启动_日志提醒用的是替身(CapturedOutput output) {
        try (ConfigurableApplicationContext context = start(AppUsingPayment.class,
                "sdp.ports.payment.provider=stub")) {
            assertThat(context.getBean(PaymentUser.class).port).isNotNull();
        }

        assertThat(output).contains("支付收银端口用的是本地替身").contains("不能用于生产环境");
    }

    @Test
    void 找不到的不是端口时_不抢着解释() {
        MissingPortFailureAnalyzer analyzer = new MissingPortFailureAnalyzer();

        assertThat(analyzer.analyze(new NoSuchBeanDefinitionException(Clock.class))).isNull();
        assertThat(analyzer.analyze(new NoSuchBeanDefinitionException("someBean"))).isNull();
        assertThat(analyzer.analyze(new NoUniqueBeanDefinitionException(PaymentCashierPort.class, "a", "b")))
                .isNull();
    }

    @Test
    void 找不到端口实现时的说明_可以兜底的端口会提到none() {
        MissingPortFailureAnalyzer analyzer = new MissingPortFailureAnalyzer();

        FailureAnalysis payment = analyzer.analyze(new NoSuchBeanDefinitionException(PaymentCashierPort.class));
        FailureAnalysis bankTransfer =
                analyzer.analyze(new NoSuchBeanDefinitionException(BankTransferReconciliationPort.class));

        assertThat(payment.getAction()).contains("sdp.ports.payment.provider").contains("stub").contains("huodaizi")
                .doesNotContain("none");
        assertThat(bankTransfer.getAction()).contains("sdp.ports.bank-transfer.provider").contains("none");
    }

    @Test
    void 端口配置错误的说明原样带出原因和改法() {
        PortConfigurationException failure = new PortConfigurationException("哪里不对", "怎么改");

        FailureAnalysis analysis = new PortConfigurationFailureAnalyzer().analyze(failure);

        assertThat(analysis.getDescription()).isEqualTo("哪里不对");
        assertThat(analysis.getAction()).isEqualTo("怎么改");
        assertThat(analysis.getCause()).isSameAs(failure);
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(SdpPortsAutoConfiguration.class)
    static class AppWithoutPorts {
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(SdpPortsAutoConfiguration.class)
    static class AppUsingPayment {

        @Bean
        PaymentUser paymentUser(PaymentCashierPort port) {
            return new PaymentUser(port);
        }
    }

    static class PaymentUser {

        final PaymentCashierPort port;

        PaymentUser(PaymentCashierPort port) {
            this.port = port;
        }
    }
}
