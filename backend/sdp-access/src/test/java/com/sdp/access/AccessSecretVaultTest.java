package com.sdp.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.AccessSecretVault.Sealed;
import com.sdp.common.crypto.CryptoException;
import com.sdp.common.crypto.LocalMasterKeyPort;
import com.sdp.common.crypto.MasterKeyPort;
import com.sdp.common.crypto.MasterKeyPort.WrappedKey;
import com.sdp.common.error.BizException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/**
 * 密钥入库前的加密：库里那一列放的是什么、解不解得开、放错地方认不认。
 */
class AccessSecretVaultTest {

    private static final String PLAIN = "sk_live_" + "0123456789abcdef0123456789ab7c2e";
    private static final long ENTERPRISE = 9615001L;

    private final AccessSecretVault vault = new AccessSecretVault(new LocalMasterKeyPort(key((byte) 7)));

    private static String key(byte fill) {
        byte[] bytes = new byte[32];
        java.util.Arrays.fill(bytes, fill);
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static void assertVaultFailed(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class, e -> {
            assertThat(e.errorCode()).isEqualTo(AccessErrorCode.ACCESS_SECRET_VAULT_FAILED);
            assertThat(e.getCause()).as("不带原因，原因里可能有密钥的内容").isNull();
            assertThat(String.valueOf(e.getMessage())).doesNotContain("sk_live");
        });
    }

    @Test
    void 加密以后解得回来_解出来的就是密钥这个字符串的字节() {
        Sealed sealed = vault.seal(ENTERPRISE, 501L, 1, new AccessSecretPlain(PLAIN));
        assertThat(sealed.masterKeyId()).isEqualTo(LocalMasterKeyPort.KEY_ID);
        assertThat(vault.open(ENTERPRISE, 501L, 1, sealed)).isEqualTo(PLAIN.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void 密文里找不到明文_同一把密钥两次加密的密文不一样() {
        Sealed first = vault.seal(ENTERPRISE, 501L, 1, new AccessSecretPlain(PLAIN));
        Sealed second = vault.seal(ENTERPRISE, 501L, 1, new AccessSecretPlain(PLAIN));
        assertThat(first.cipher()).isNotEqualTo(second.cipher());
        String raw = new String(first.cipher(), StandardCharsets.ISO_8859_1);
        assertThat(raw).doesNotContain(PLAIN).doesNotContain("0123456789abcdef").doesNotContain("sk_live");
        assertThat(first.cipher().length).as("放得进 VARBINARY(512)").isLessThanOrEqualTo(512);
        assertThat(first.toString()).doesNotContain("sk_live");
    }

    @Test
    void 挪到别的企业_别的密钥编号_别的序号名下都解不开() {
        Sealed sealed = vault.seal(ENTERPRISE, 501L, 1, new AccessSecretPlain(PLAIN));
        assertVaultFailed(() -> vault.open(ENTERPRISE + 1, 501L, 1, sealed));
        assertVaultFailed(() -> vault.open(ENTERPRISE, 502L, 1, sealed));
        assertVaultFailed(() -> vault.open(ENTERPRISE, 501L, 2, sealed));
    }

    @Test
    void 密文被改过_换了主密钥_都解不开() {
        Sealed sealed = vault.seal(ENTERPRISE, 501L, 1, new AccessSecretPlain(PLAIN));
        byte[] tampered = sealed.cipher().clone();
        tampered[tampered.length - 1] ^= 1;
        assertVaultFailed(() -> vault.open(ENTERPRISE, 501L, 1, new Sealed(sealed.masterKeyId(), tampered)));

        AccessSecretVault other = new AccessSecretVault(new LocalMasterKeyPort(key((byte) 8)));
        assertVaultFailed(() -> other.open(ENTERPRISE, 501L, 1, sealed));
    }

    @Test
    void 密钥端口出错_报5840_不带原因() {
        MasterKeyPort broken = new MasterKeyPort() {
            @Override
            public WrappedKey wrap(byte[] dataKey, long enterpriseId, int keyVersion) {
                throw new CryptoException("包含 " + new String(dataKey, StandardCharsets.UTF_8));
            }

            @Override
            public byte[] unwrap(WrappedKey wrapped, long enterpriseId, int keyVersion) {
                throw new CryptoException("解不开");
            }
        };
        AccessSecretVault failing = new AccessSecretVault(broken);
        assertVaultFailed(() -> failing.seal(ENTERPRISE, 501L, 1, new AccessSecretPlain(PLAIN)));
        assertVaultFailed(() -> failing.open(ENTERPRISE, 501L, 1, new Sealed("local", new byte[40])));
    }
}
