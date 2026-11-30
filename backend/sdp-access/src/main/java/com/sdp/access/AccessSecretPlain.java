package com.sdp.access;

import java.util.Objects;

/**
 * 密钥的明文。只在创建应用和轮换密钥的那一次返回给调用方，库里不存，日志、审计、通知、异常里都不许出现。
 *
 * <p>特意不做成 record：record 的 toString 会把内容带出来。要拿内容只有 {@link #reveal()} 一个入口，
 * 用到的地方一搜就能找全（现在只有两处：加密后入库、放进接口的返回）。
 */
public final class AccessSecretPlain {

    private static final int TAIL_LENGTH = 4;

    private final String value;

    public AccessSecretPlain(String value) {
        this.value = Objects.requireNonNull(value);
        if (value.length() <= TAIL_LENGTH) {
            throw new IllegalArgumentException("密钥太短");
        }
    }

    /** 明文。 */
    public String reveal() {
        return value;
    }

    /** 末四位，页面上用来认是哪一把。 */
    public String tail() {
        return value.substring(value.length() - TAIL_LENGTH);
    }

    /** 不输出内容。 */
    @Override
    public String toString() {
        return "AccessSecretPlain{****}";
    }
}
