package com.sdp.access;

/**
 * 一把密钥的状态。应用的状态看 {@link AccessAppStatus}，这里只说这一把密钥本身。
 */
public enum AccessSecretStatus {

    /** 现行的密钥。一个应用任何时候只有一把。 */
    ACTIVE,

    /** 轮换以后还在并行期里的旧密钥，到 retireAt 失效。 */
    RETIRING,

    /** 已经失效，库里的密文已经清掉。 */
    RETIRED
}
