package com.sdp.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AccessKeyGeneratorTest {

    private final AccessKeyGenerator generator = new AccessKeyGenerator();

    @Test
    void 应用标识_正式是hy开头_沙箱是sbx开头_后面十四位十六进制() {
        assertThat(generator.newAppKey(AccessEnv.PROD)).matches("hy[0-9a-f]{14}");
        assertThat(generator.newAppKey(AccessEnv.SANDBOX)).matches("sbx[0-9a-f]{14}");
    }

    @Test
    void 密钥_正式和沙箱开头不同_后面三十二位十六进制() {
        assertThat(generator.newSecret(AccessEnv.PROD).reveal()).matches("sk_live_[0-9a-f]{32}");
        assertThat(generator.newSecret(AccessEnv.SANDBOX).reveal()).matches("sk_test_[0-9a-f]{32}");
    }

    @Test
    void 每次都不一样() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            assertThat(seen.add(generator.newSecret(AccessEnv.PROD).reveal())).isTrue();
            assertThat(seen.add(generator.newAppKey(AccessEnv.PROD))).isTrue();
        }
    }

    @Test
    void 明文对象_打印出来不带内容_只有末四位能单独拿() {
        AccessSecretPlain plain = new AccessSecretPlain("sk_live_" + "0123456789abcdef0123456789ab7c2e");
        assertThat(plain.toString()).doesNotContain("0123").doesNotContain("7c2e").doesNotContain("sk_live");
        assertThat(String.valueOf(plain)).isEqualTo(plain.toString());
        assertThat("x" + plain).doesNotContain("7c2e");
        assertThat(plain.tail()).isEqualTo("7c2e");
        assertThat(plain.reveal()).isEqualTo("sk_live_" + "0123456789abcdef0123456789ab7c2e");
        assertThatThrownBy(() -> new AccessSecretPlain("abcd")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 环境的叫法和开头照原型() {
        assertThat(AccessEnv.PROD.label()).isEqualTo("正式环境");
        assertThat(AccessEnv.SANDBOX.label()).isEqualTo("沙箱环境");
        assertThat(AccessEnv.values()).hasSize(2);
    }
}
