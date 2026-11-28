package com.sdp.detail.crypto.persistence.detail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.common.crypto.CryptoException;
import com.sdp.common.crypto.EnterpriseDataKeyStore.StoredDataKey;
import com.sdp.common.crypto.FieldCrypto;
import com.sdp.common.crypto.LocalMasterKeyPort;
import com.sdp.common.crypto.MasterKeyPort.WrappedKey;
import com.sdp.common.crypto.SdpCryptoAutoConfiguration;
import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * 企业数据密钥存在明细库里，连真的 TiDB。用一张和正式的 enterprise_data_key 结构相同的临时表，不动正式的表。
 */
@SdpIntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class EnterpriseDataKeyIT {

    private static final SdpTestEnv ENV = SdpTestEnv.get();
    private static final String TABLE = "it_enterprise_data_key";
    private static final String PRICE_TABLE = "it_encrypted_price";
    private static final long ENTERPRISE_A = 9_200_001L;
    private static final long ENTERPRISE_B = 9_200_002L;

    private static JdbcTemplate admin;

    private static JdbcTemplate as(String account) {
        return new JdbcTemplate(new DriverManagerDataSource(ENV.tidbUrl(SdpDatabase.DETAIL), account,
                ENV.tidbPassword(account)));
    }

    @BeforeAll
    static void createTables() throws IOException {
        ENV.requireUp();
        admin = as(ENV.tidbAdminAccount());
        // 照着正式的迁移脚本建，只换表名
        String ddl = Files.readString(ENV.repoRoot().resolve("deploy/migration/tidb/detail/V1__enterprise_data_key.sql"))
                .replaceAll("(?m)^--.*$", "").trim().replaceAll(";$", "");
        assertThat(ddl).contains("CREATE TABLE enterprise_data_key (").doesNotContain(";");
        admin.execute("DROP TABLE IF EXISTS " + SdpTestEnv.requireItName(TABLE));
        admin.execute("DROP TABLE IF EXISTS " + SdpTestEnv.requireItName(PRICE_TABLE));
        admin.execute(ddl.replace("CREATE TABLE enterprise_data_key (", "CREATE TABLE " + TABLE + " ("));
        admin.execute("CREATE TABLE " + PRICE_TABLE + " (enterprise_id BIGINT NOT NULL, id BIGINT NOT NULL, "
                + "unit_price_enc VARBINARY(64) NULL, PRIMARY KEY (enterprise_id, id) CLUSTERED)");
    }

    @AfterAll
    static void dropTables() {
        admin.execute("DROP TABLE IF EXISTS " + SdpTestEnv.requireItName(TABLE));
        admin.execute("DROP TABLE IF EXISTS " + SdpTestEnv.requireItName(PRICE_TABLE));
    }

    @BeforeEach
    void clean() {
        admin.execute("TRUNCATE TABLE " + TABLE);
        admin.execute("TRUNCATE TABLE " + PRICE_TABLE);
    }

    private static FieldCrypto crypto(SdpApp app) {
        return new FieldCrypto(new LocalMasterKeyPort(ENV.localMasterKey()),
                new JdbcEnterpriseDataKeyStore(as(app.transactionalAccount()), TABLE));
    }

    @Test
    void 保存和读取_版本号最大的是当前的_同一个版本存不进第二次() {
        JdbcEnterpriseDataKeyStore store = new JdbcEnterpriseDataKeyStore(as("sdp_processor"), TABLE);
        assertThat(store.findLatest(ENTERPRISE_A)).isEmpty();
        assertThat(store.find(ENTERPRISE_A, 1)).isEmpty();

        byte[] wrapped1 = {1, 2, 3, 0, -1};
        assertThat(store.insertIfAbsent(new StoredDataKey(ENTERPRISE_A, 1, new WrappedKey("local", wrapped1)))).isTrue();
        assertThat(store.insertIfAbsent(new StoredDataKey(ENTERPRISE_A, 1, new WrappedKey("local", new byte[] {9}))))
                .isFalse();
        assertThat(store.insertIfAbsent(new StoredDataKey(ENTERPRISE_A, 2, new WrappedKey("kms-7", new byte[] {7}))))
                .isTrue();
        assertThat(store.insertIfAbsent(new StoredDataKey(ENTERPRISE_B, 1, new WrappedKey("local", new byte[] {5}))))
                .isTrue();

        StoredDataKey first = store.find(ENTERPRISE_A, 1).orElseThrow();
        assertThat(first.wrappedKey().wrapped()).isEqualTo(wrapped1);
        assertThat(first.wrappedKey().masterKeyId()).isEqualTo("local");
        StoredDataKey latest = store.findLatest(ENTERPRISE_A).orElseThrow();
        assertThat(latest.keyVersion()).isEqualTo(2);
        assertThat(latest.wrappedKey().masterKeyId()).isEqualTo("kms-7");
        assertThat(store.findLatest(ENTERPRISE_B).orElseThrow().keyVersion()).isEqualTo(1);
    }

    @Test
    void 数据处理加密写入_下游自查和聚合用各自的账号解密() {
        BigDecimal price = new BigDecimal("4285.50");
        byte[] encrypted = crypto(SdpApp.PROCESSOR).encryptDecimal(ENTERPRISE_A, "it_encrypted_price.unit_price_enc", price);
        as("sdp_processor").update("INSERT INTO " + PRICE_TABLE + " (enterprise_id, id, unit_price_enc) VALUES (?, ?, ?)",
                ENTERPRISE_A, 1L, encrypted);

        for (SdpApp reader : new SdpApp[] {SdpApp.DOWNSTREAM_API, SdpApp.AGGREGATOR}) {
            byte[] stored = as(reader.transactionalAccount()).queryForObject("SELECT unit_price_enc FROM " + PRICE_TABLE
                    + " WHERE enterprise_id = ? AND id = ?", byte[].class, ENTERPRISE_A, 1L);
            assertThat(crypto(reader).decryptDecimal(ENTERPRISE_A, "it_encrypted_price.unit_price_enc", stored))
                    .as(reader.artifactId()).isEqualTo(price);
        }
    }

    @Test
    void 库里存的是密文_看不到价格() {
        byte[] encrypted = crypto(SdpApp.PROCESSOR).encryptDecimal(ENTERPRISE_A, "it_encrypted_price.unit_price_enc",
                new BigDecimal("4285.50"));
        admin.update("INSERT INTO " + PRICE_TABLE + " (enterprise_id, id, unit_price_enc) VALUES (?, ?, ?)",
                ENTERPRISE_A, 2L, encrypted);
        String hex = admin.queryForObject("SELECT HEX(unit_price_enc) FROM " + PRICE_TABLE + " WHERE id = 2", String.class);
        assertThat(hex).hasSize(FieldCrypto.DECIMAL_CIPHERTEXT_BYTES * 2);
        // 既没有文本形式的 4285，也没有它的二进制形式（428550 的十六进制是 068A06）
        assertThat(hex).doesNotContain("34323835").doesNotContain("068A06");
        // 数据密钥也是密文：60 个字节，不是 32 个字节的明文密钥
        assertThat(admin.queryForObject("SELECT LENGTH(wrapped_key) FROM " + TABLE, Integer.class)).isEqualTo(60);
    }

    @Test
    void 拿甲企业的密文按乙企业解密_失败() {
        FieldCrypto crypto = crypto(SdpApp.PROCESSOR);
        byte[] ofA = crypto.encryptDecimal(ENTERPRISE_A, "t.price", new BigDecimal("4285.50"));
        crypto.encryptDecimal(ENTERPRISE_B, "t.price", new BigDecimal("1.00"));
        assertThatThrownBy(() -> crypto(SdpApp.DOWNSTREAM_API).decryptDecimal(ENTERPRISE_B, "t.price", ofA))
                .isInstanceOf(CryptoException.class);
    }

    @Test
    void 只读的账号生成不了数据密钥_下游自查不能给企业建密钥() {
        assertThatThrownBy(() -> crypto(SdpApp.DOWNSTREAM_API).encryptDecimal(ENTERPRISE_A, "t.price", BigDecimal.ONE))
                .hasStackTraceContaining("denied");
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + TABLE, Integer.class)).isZero();
    }

    @Test
    void 轮换以后_库里多一个版本_旧版本还在_新旧密文都能解() {
        FieldCrypto crypto = crypto(SdpApp.PROCESSOR);
        byte[] old = crypto.encryptDecimal(ENTERPRISE_A, "t.price", new BigDecimal("10.00"));
        assertThat(crypto.rotateKey(ENTERPRISE_A)).isEqualTo(2);
        byte[] fresh = crypto.encryptDecimal(ENTERPRISE_A, "t.price", new BigDecimal("20.00"));
        assertThat(admin.queryForList("SELECT key_version FROM " + TABLE + " WHERE enterprise_id = ? ORDER BY key_version",
                Integer.class, ENTERPRISE_A)).containsExactly(1, 2);
        FieldCrypto reader = crypto(SdpApp.DOWNSTREAM_API);
        assertThat(reader.decryptDecimal(ENTERPRISE_A, "t.price", old)).isEqualTo(new BigDecimal("10.00"));
        assertThat(reader.decryptDecimal(ENTERPRISE_A, "t.price", fresh)).isEqualTo(new BigDecimal("20.00"));
    }

    @Test
    void 日志里没有明文价格和主密钥(CapturedOutput output) {
        FieldCrypto crypto = crypto(SdpApp.PROCESSOR);
        byte[] encrypted = crypto.encryptDecimal(ENTERPRISE_A, "t.price", new BigDecimal("987654.32"));
        crypto.decryptDecimal(ENTERPRISE_A, "t.price", encrypted);
        assertThat(output.getAll()).doesNotContain("987654.32").doesNotContain(ENV.localMasterKey());
    }

    // ------------------------------------------------------------ 自动配置

    private static ApplicationContextRunner runner(SdpApp app) {
        ApplicationContextRunner runner = new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(
                SdpDataSourceAutoConfiguration.class, SdpCryptoAutoConfiguration.class,
                SdpDetailCryptoAutoConfiguration.class));
        for (Map.Entry<String, String> entry : ENV.dataSourceProperties(app).entrySet()) {
            runner = runner.withPropertyValues(entry.getKey() + "=" + entry.getValue());
        }
        return runner;
    }

    @Test
    void 配置了明细库和主密钥的应用_有字段加密组件() {
        runner(SdpApp.PROCESSOR).withPropertyValues("sdp.crypto.local-master-key=" + ENV.localMasterKey())
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(FieldCrypto.class);
                    assertThat(context).hasSingleBean(JdbcEnterpriseDataKeyStore.class);
                });
    }

    @Test
    void 配置了明细库但没有主密钥_启动失败_提示怎么配() {
        // 明确给一个空值：开发机上就算设置了同名的环境变量，也不影响这个测试
        runner(SdpApp.PROCESSOR).withPropertyValues("sdp.crypto.local-master-key=").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining("SDP_CRYPTO_LOCAL_MASTER_KEY");
        });
    }

    @Test
    void 没有明细库的应用_没有字段加密组件_也不要求主密钥() {
        runner(SdpApp.BIZ_API).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(FieldCrypto.class);
        });
    }
}
