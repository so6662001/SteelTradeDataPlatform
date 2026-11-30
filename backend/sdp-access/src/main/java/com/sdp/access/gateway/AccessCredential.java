package com.sdp.access.gateway;

import com.sdp.access.AccessAppStatus;
import com.sdp.access.AccessEnv;
import com.sdp.access.IpWhitelist;
import java.time.LocalDateTime;
import java.util.List;
import javax.crypto.SecretKey;

/**
 * 网关验一次调用要用的东西：应用是谁家的、哪个环境的、停没停用、白名单、还能用的密钥。
 *
 * <p>这个对象可以放进网关的本地缓存：{@link #version} 是应用的版本号，库里的版本号变了就该重读
 * （{@link AccessCredentialReader#versionOf}）。密钥到期、并行期结束不会改版本号，所以每把密钥带着自己的
 * “到什么时候不能用”，验签时按当时的时间判断，缓存着也不会多认一刻。
 *
 * @param appId            应用的内部标识（写调用日志用）
 * @param appKey           应用标识
 * @param enterpriseId     所属企业
 * @param env              环境。沙箱的应用只能调沙箱地址，正式的只能调正式地址，由网关比对
 * @param sourceSystem     来源系统编码
 * @param status           应用的状态
 * @param version          应用的版本号
 * @param whitelistEnabled IP 白名单开没开
 * @param whitelist        IP 白名单
 * @param keys             还没失效的密钥，新的在前：一把现行的，轮换中再加一把并行期里的旧密钥
 */
public record AccessCredential(long appId, String appKey, long enterpriseId, AccessEnv env, String sourceSystem,
                               AccessAppStatus status, long version, boolean whitelistEnabled, IpWhitelist whitelist,
                               List<SigningKey> keys) {

    public AccessCredential {
        keys = List.copyOf(keys);
    }

    /**
     * 一把能验签的密钥。
     *
     * @param secretId   密钥编号
     * @param key        验签用的密钥对象
     * @param validUntil 到什么时候不能用（不含这一刻）：有效期和并行期结束里早的那个
     */
    public record SigningKey(long secretId, SecretKey key, LocalDateTime validUntil) {

        /** 不输出密钥。 */
        @Override
        public String toString() {
            return "SigningKey{secretId=" + secretId + "}";
        }
    }

    /** 应用没有停用。停用的应用密钥立即失效（原型：返回 1001 密钥无效）。 */
    public boolean enabled() {
        return status != AccessAppStatus.DISABLED;
    }

    /** 来源地址过不过得了白名单：没开白名单都过。 */
    public boolean ipAllowed(String remoteAddress) {
        return !whitelistEnabled || whitelist.contains(remoteAddress);
    }

    /**
     * 签名对不对：应用没停用，而且有一把此刻还能用的密钥算出来的签名和对方给的一样。
     *
     * @param now 此刻（东八区）
     */
    public boolean signatureValid(String signingString, String signature, LocalDateTime now) {
        if (!enabled()) {
            return false;
        }
        boolean valid = false;
        for (SigningKey key : keys) {
            // 每一把都比，不提前退出：不让耗时透露是哪一把对上的
            boolean usable = now.isBefore(key.validUntil());
            valid |= AccessSignature.matches(key.key(), signingString, signature) && usable;
        }
        return valid;
    }

    /** 此刻有没有还能用的密钥。全部过期时网关可以直接告诉对方密钥已失效。 */
    public boolean hasUsableKey(LocalDateTime now) {
        return keys.stream().anyMatch(key -> now.isBefore(key.validUntil()));
    }
}
