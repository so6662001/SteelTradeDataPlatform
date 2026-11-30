package com.sdp.access;

import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * 生成应用标识和密钥。都用 JDK 的 {@link SecureRandom}，不用时间、标识之类猜得到的东西。
 *
 * <p>样子照原型 downstream/api-access.html：应用标识是环境的开头（hy、sbx）加 14 位十六进制，
 * 密钥是环境的开头（sk_live_、sk_test_）加 32 位十六进制，也就是 128 位随机数。
 */
public final class AccessKeyGenerator {

    static final int APP_KEY_RANDOM_BYTES = 7;
    static final int SECRET_RANDOM_BYTES = 16;

    private final SecureRandom random;

    public AccessKeyGenerator() {
        this(new SecureRandom());
    }

    public AccessKeyGenerator(SecureRandom random) {
        this.random = random;
    }

    public String newAppKey(AccessEnv env) {
        return env.appKeyPrefix() + hex(APP_KEY_RANDOM_BYTES);
    }

    public AccessSecretPlain newSecret(AccessEnv env) {
        return new AccessSecretPlain(env.secretPrefix() + hex(SECRET_RANDOM_BYTES));
    }

    private String hex(int bytes) {
        byte[] buffer = new byte[bytes];
        random.nextBytes(buffer);
        return HexFormat.of().formatHex(buffer);
    }
}
