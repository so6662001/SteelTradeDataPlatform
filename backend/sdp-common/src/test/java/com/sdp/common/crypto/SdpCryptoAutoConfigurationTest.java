package com.sdp.common.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;

class SdpCryptoAutoConfigurationTest {

    /** 用一个空的环境：开发机上就算设置了 SDP_CRYPTO_LOCAL_MASTER_KEY 环境变量，也不影响这些测试。 */
    private final ApplicationContextRunner runner = new ApplicationContextRunner(() -> {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.setEnvironment(new MockEnvironment());
        return context;
    }).withConfiguration(AutoConfigurations.of(SdpCryptoAutoConfiguration.class));

    @Test
    void 没有配置本地主密钥_就没有密钥端口_代码里没有默认的主密钥() {
        runner.run(context -> assertThat(context).doesNotHaveBean(MasterKeyPort.class));
        runner.withPropertyValues("sdp.crypto.local-master-key=")
                .run(context -> assertThat(context).doesNotHaveBean(MasterKeyPort.class));
    }

    @Test
    void 配置了本地主密钥_用本地替身() {
        String key = Base64.getEncoder().encodeToString("sdp-unit-test-master-key-0000001".getBytes(StandardCharsets.UTF_8));
        runner.withPropertyValues("sdp.crypto.local-master-key=" + key)
                .run(context -> assertThat(context).getBean(MasterKeyPort.class).isInstanceOf(LocalMasterKeyPort.class));
    }

    @Test
    void 配置的主密钥不合法_启动失败() {
        runner.withPropertyValues("sdp.crypto.local-master-key=abc")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void 已经有别的密钥端口时_不用本地替身() {
        MasterKeyPort real = new LocalMasterKeyPort(Base64.getEncoder().encodeToString(new byte[32]));
        runner.withBean("kmsMasterKeyPort", MasterKeyPort.class, () -> real)
                .withPropertyValues("sdp.crypto.local-master-key=" + Base64.getEncoder().encodeToString(new byte[32]))
                .run(context -> assertThat(context).getBean(MasterKeyPort.class).isSameAs(real));
    }

    @Test
    void 公共默认配置里的主密钥只从环境变量来_没有写死的值() throws IOException {
        String defaults = Files.readString(Path.of("src/main/resources/sdp-defaults.properties"));
        assertThat(defaults).contains("sdp.crypto.local-master-key=${SDP_CRYPTO_LOCAL_MASTER_KEY:}");
        // 正式代码里不出现测试环境的那个主密钥
        String testEnvKey = "c2RwLXRlc3QtZW52LW1hc3Rlci1rZXktMjAyNi0wMDE=";
        try (Stream<Path> files = Files.walk(Path.of("src/main"))) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                assertThat(Files.readString(file)).as(file.toString()).doesNotContain(testEnvKey);
            }
        }
    }
}
