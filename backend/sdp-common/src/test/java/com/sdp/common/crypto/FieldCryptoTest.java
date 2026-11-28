package com.sdp.common.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.crypto.EnterpriseDataKeyStore.StoredDataKey;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * 字段加密：价格与金额列的加解密（docs/dev/architecture.md 第 3.5 节）。
 */
@ExtendWith(OutputCaptureExtension.class)
class FieldCryptoTest {

    /** 只在测试里用的主密钥。 */
    private static final String MASTER_KEY = Base64.getEncoder()
            .encodeToString("sdp-unit-test-master-key-0000001".getBytes(StandardCharsets.UTF_8));
    private static final String PRICE = "sales_line.unit_price";
    private static final String AMOUNT = "sales_line.amount";
    private static final long ENTERPRISE_A = 1001L;
    private static final long ENTERPRISE_B = 1002L;

    private InMemoryDataKeyStore store;
    private FieldCrypto crypto;

    @BeforeEach
    void setUp() {
        store = new InMemoryDataKeyStore();
        crypto = new FieldCrypto(new LocalMasterKeyPort(MASTER_KEY), store);
    }

    @Test
    void 加密再解密_得到原值_小数位数也不变() {
        for (String text : List.of("0", "0.00", "4285.50", "-12.345", "1", "99999999999999999999.999999",
                "-99999999999999999999.999999", "1E+3", "0.000001")) {
            BigDecimal value = new BigDecimal(text);
            byte[] ciphertext = crypto.encryptDecimal(ENTERPRISE_A, PRICE, value);
            BigDecimal decrypted = crypto.decryptDecimal(ENTERPRISE_A, PRICE, ciphertext);
            assertThat(decrypted).as(text).isEqualTo(value);
            assertThat(decrypted.scale()).as(text).isEqualTo(value.scale());
        }
    }

    @Test
    void 空值加密解密还是空值() {
        assertThat(crypto.encryptDecimal(ENTERPRISE_A, PRICE, null)).isNull();
        assertThat(crypto.decryptDecimal(ENTERPRISE_A, PRICE, null)).isNull();
    }

    @Test
    void 换一个企业解不开() {
        byte[] ciphertext = crypto.encryptDecimal(ENTERPRISE_A, PRICE, new BigDecimal("4285.50"));
        // 乙企业自己也有密钥
        crypto.encryptDecimal(ENTERPRISE_B, PRICE, new BigDecimal("1.00"));
        assertThatThrownBy(() -> crypto.decryptDecimal(ENTERPRISE_B, PRICE, ciphertext))
                .isInstanceOf(CryptoException.class);
    }

    @Test
    void 乙企业还没有密钥时拿甲企业的密文去解_解不开_也不会给乙企业生成密钥() {
        byte[] ciphertext = crypto.encryptDecimal(ENTERPRISE_A, PRICE, new BigDecimal("4285.50"));
        assertThatThrownBy(() -> crypto.decryptDecimal(ENTERPRISE_B, PRICE, ciphertext))
                .isInstanceOf(CryptoException.class);
        assertThat(store.findLatest(ENTERPRISE_B)).isEmpty();
    }

    @Test
    void 把甲企业加密后的数据密钥换给乙企业_解不开() {
        byte[] ciphertext = crypto.encryptDecimal(ENTERPRISE_A, PRICE, new BigDecimal("4285.50"));
        StoredDataKey keyOfA = store.findLatest(ENTERPRISE_A).orElseThrow();
        store.insertIfAbsent(new StoredDataKey(ENTERPRISE_B, 1, keyOfA.wrappedKey()));
        FieldCrypto fresh = new FieldCrypto(new LocalMasterKeyPort(MASTER_KEY), store);
        assertThatThrownBy(() -> fresh.decryptDecimal(ENTERPRISE_B, PRICE, ciphertext))
                .isInstanceOf(CryptoException.class);
    }

    @Test
    void 换一个字段解不开() {
        byte[] ciphertext = crypto.encryptDecimal(ENTERPRISE_A, PRICE, new BigDecimal("4285.50"));
        assertThatThrownBy(() -> crypto.decryptDecimal(ENTERPRISE_A, AMOUNT, ciphertext))
                .isInstanceOf(CryptoException.class);
    }

    @Test
    void 密文任何一个字节被改过_解密失败() {
        byte[] ciphertext = crypto.encryptDecimal(ENTERPRISE_A, PRICE, new BigDecimal("4285.50"));
        for (int i = 0; i < ciphertext.length; i++) {
            byte[] tampered = ciphertext.clone();
            tampered[i] ^= 0x01;
            assertThatThrownBy(() -> crypto.decryptDecimal(ENTERPRISE_A, PRICE, tampered))
                    .as("改第 %d 个字节", i).isInstanceOf(CryptoException.class);
        }
        assertThatThrownBy(() -> crypto.decryptDecimal(ENTERPRISE_A, PRICE,
                Arrays.copyOf(ciphertext, ciphertext.length - 1))).isInstanceOf(CryptoException.class);
        assertThatThrownBy(() -> crypto.decryptDecimal(ENTERPRISE_A, PRICE, new byte[3]))
                .isInstanceOf(CryptoException.class);
    }

    @Test
    void 同一个值两次加密_密文不同() {
        BigDecimal value = new BigDecimal("4285.50");
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            assertThat(seen.add(HexFormat.of().formatHex(crypto.encryptDecimal(ENTERPRISE_A, PRICE, value)))).isTrue();
        }
    }

    @Test
    void 不管金额多大_密文一样长_放得进六十四个字节的列() {
        for (String text : List.of("0", "0.01", "4285.50", "-99999999999999999999.999999")) {
            assertThat(crypto.encryptDecimal(ENTERPRISE_A, PRICE, new BigDecimal(text)))
                    .hasSize(FieldCrypto.DECIMAL_CIPHERTEXT_BYTES);
        }
        assertThat(FieldCrypto.DECIMAL_CIPHERTEXT_BYTES).isLessThanOrEqualTo(64);
    }

    @Test
    void 密文里看不到明文() {
        byte[] ciphertext = crypto.encrypt(ENTERPRISE_A, "x.remark", "单价四千二百八十五".getBytes(StandardCharsets.UTF_8));
        assertThat(new String(ciphertext, StandardCharsets.UTF_8)).doesNotContain("单价");
        assertThat(new String(crypto.decrypt(ENTERPRISE_A, "x.remark", ciphertext), StandardCharsets.UTF_8))
                .isEqualTo("单价四千二百八十五");
    }

    @Test
    void 每个企业的数据密钥不同_保存的是加密后的() {
        crypto.encryptDecimal(ENTERPRISE_A, PRICE, BigDecimal.ONE);
        crypto.encryptDecimal(ENTERPRISE_B, PRICE, BigDecimal.ONE);
        StoredDataKey a = store.findLatest(ENTERPRISE_A).orElseThrow();
        StoredDataKey b = store.findLatest(ENTERPRISE_B).orElseThrow();
        assertThat(a.keyVersion()).isEqualTo(1);
        assertThat(a.wrappedKey().masterKeyId()).isEqualTo(LocalMasterKeyPort.KEY_ID);
        assertThat(a.wrappedKey().wrapped()).isNotEqualTo(b.wrappedKey().wrapped());
        // 32 个字节的密钥加密后是 12 + 32 + 16 个字节，不是明文
        assertThat(a.wrappedKey().wrapped()).hasSize(60);
    }

    @Test
    void 换了主密钥_解不开() {
        byte[] ciphertext = crypto.encryptDecimal(ENTERPRISE_A, PRICE, new BigDecimal("4285.50"));
        String otherKey = Base64.getEncoder()
                .encodeToString("sdp-unit-test-master-key-0000002".getBytes(StandardCharsets.UTF_8));
        FieldCrypto other = new FieldCrypto(new LocalMasterKeyPort(otherKey), store);
        assertThatThrownBy(() -> other.decryptDecimal(ENTERPRISE_A, PRICE, ciphertext))
                .isInstanceOf(CryptoException.class);
    }

    @Test
    void 轮换密钥以后_旧密文照样能解_新密文用新版本() {
        BigDecimal value = new BigDecimal("4285.50");
        byte[] old = crypto.encryptDecimal(ENTERPRISE_A, PRICE, value);
        assertThat(crypto.rotateKey(ENTERPRISE_A)).isEqualTo(2);
        byte[] fresh = crypto.encryptDecimal(ENTERPRISE_A, PRICE, value);
        assertThat(keyVersionOf(old)).isEqualTo(1);
        assertThat(keyVersionOf(fresh)).isEqualTo(2);
        assertThat(crypto.decryptDecimal(ENTERPRISE_A, PRICE, old)).isEqualTo(value);
        assertThat(crypto.decryptDecimal(ENTERPRISE_A, PRICE, fresh)).isEqualTo(value);
        // 另一个实例（没有缓存）也都能解
        FieldCrypto another = new FieldCrypto(new LocalMasterKeyPort(MASTER_KEY), store);
        assertThat(another.decryptDecimal(ENTERPRISE_A, PRICE, old)).isEqualTo(value);
        assertThat(another.decryptDecimal(ENTERPRISE_A, PRICE, fresh)).isEqualTo(value);
    }

    @Test
    void 别的实例轮换了密钥_本实例在缓存到期后开始用新版本() {
        AtomicLong nanos = new AtomicLong();
        FieldCrypto mine = new FieldCrypto(new LocalMasterKeyPort(MASTER_KEY), store, 100, Duration.ofMinutes(5),
                nanos::get);
        mine.encryptDecimal(ENTERPRISE_A, PRICE, BigDecimal.ONE);
        crypto.rotateKey(ENTERPRISE_A);
        assertThat(keyVersionOf(mine.encryptDecimal(ENTERPRISE_A, PRICE, BigDecimal.ONE))).isEqualTo(1);
        nanos.addAndGet(Duration.ofMinutes(5).toNanos() + 1);
        assertThat(keyVersionOf(mine.encryptDecimal(ENTERPRISE_A, PRICE, BigDecimal.ONE))).isEqualTo(2);
    }

    @Test
    void 两个实例同时给一个企业生成第一版密钥_以先存进去的为准_互相能解() {
        // 模拟另一个实例抢先：本实例第一次查的时候还没有，存的时候已经有了
        FieldCrypto first = new FieldCrypto(new LocalMasterKeyPort(MASTER_KEY), store);
        InMemoryDataKeyStore racing = new InMemoryDataKeyStore() {
            private boolean raced;

            @Override
            public synchronized Optional<StoredDataKey> findLatest(long enterpriseId) {
                if (!raced) {
                    raced = true;
                    first.encryptDecimal(enterpriseId, PRICE, BigDecimal.TEN);
                    return Optional.empty();
                }
                return store.findLatest(enterpriseId);
            }

            @Override
            public Optional<StoredDataKey> find(long enterpriseId, int keyVersion) {
                return store.find(enterpriseId, keyVersion);
            }

            @Override
            public boolean insertIfAbsent(StoredDataKey dataKey) {
                return store.insertIfAbsent(dataKey);
            }
        };
        FieldCrypto second = new FieldCrypto(new LocalMasterKeyPort(MASTER_KEY), racing);
        byte[] bySecond = second.encryptDecimal(ENTERPRISE_A, PRICE, new BigDecimal("4285.50"));
        assertThat(store.keys).hasSize(1);
        assertThat(first.decryptDecimal(ENTERPRISE_A, PRICE, bySecond)).isEqualTo(new BigDecimal("4285.50"));
    }

    @Test
    void 数据密钥只解一次_之后用缓存() {
        for (int i = 0; i < 50; i++) {
            crypto.encryptDecimal(ENTERPRISE_A, PRICE, BigDecimal.ONE);
        }
        assertThat(store.findLatestCalls).isEqualTo(1);
    }

    @Test
    void 有效数字超过可加密范围的金额_拒绝_提示里不带数值() {
        BigDecimal huge = new BigDecimal("1234567890123456789012345678901234567890.12");
        assertThatThrownBy(() -> crypto.encryptDecimal(ENTERPRISE_A, PRICE, huge))
                .isInstanceOf(CryptoException.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("123456789"));
    }

    @Test
    void 要说明是哪个字段() {
        assertThatThrownBy(() -> crypto.encryptDecimal(ENTERPRISE_A, " ", BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 日志和异常里没有明文和密钥(CapturedOutput output) {
        String plain = "987654.32";
        BigDecimal value = new BigDecimal(plain);
        byte[] ciphertext = crypto.encryptDecimal(ENTERPRISE_A, PRICE, value);
        crypto.decryptDecimal(ENTERPRISE_A, PRICE, ciphertext);
        crypto.rotateKey(ENTERPRISE_A);

        byte[] tampered = ciphertext.clone();
        tampered[tampered.length - 1] ^= 0x01;
        StringBuilder thrown = new StringBuilder();
        for (Runnable failing : List.<Runnable>of(
                () -> crypto.decryptDecimal(ENTERPRISE_A, PRICE, tampered),
                () -> crypto.decryptDecimal(ENTERPRISE_B, PRICE, ciphertext),
                () -> crypto.decryptDecimal(ENTERPRISE_A, AMOUNT, ciphertext),
                () -> new LocalMasterKeyPort("not base64 !!"),
                () -> new LocalMasterKeyPort(Base64.getEncoder().encodeToString("too-short-key".getBytes())))) {
            try {
                failing.run();
                throw new AssertionError("应该失败");
            } catch (CryptoException e) {
                for (Throwable t = e; t != null; t = t.getCause()) {
                    thrown.append(t).append('\n');
                }
            }
        }
        String everything = output.getAll() + thrown + store.keys.values() + crypto;
        assertThat(everything).doesNotContain(plain).doesNotContain("98765432")
                .doesNotContain(MASTER_KEY).doesNotContain("sdp-unit-test-master-key")
                .doesNotContain("not base64 !!").doesNotContain("too-short-key")
                .doesNotContain(HexFormat.of().formatHex(ciphertext))
                .doesNotContain(Base64.getEncoder().encodeToString(ciphertext));
        assertThat(thrown).contains("解密失败");
    }

    @Test
    void 本地主密钥必须是三十二个字节() {
        assertThatThrownBy(() -> new LocalMasterKeyPort(null)).isInstanceOf(CryptoException.class);
        assertThatThrownBy(() -> new LocalMasterKeyPort("")).isInstanceOf(CryptoException.class);
        assertThatThrownBy(() -> new LocalMasterKeyPort(Base64.getEncoder().encodeToString(new byte[16])))
                .isInstanceOf(CryptoException.class).hasMessageContaining("32 个字节");
    }

    private static int keyVersionOf(byte[] ciphertext) {
        return java.nio.ByteBuffer.wrap(ciphertext, 1, 4).getInt();
    }
}
