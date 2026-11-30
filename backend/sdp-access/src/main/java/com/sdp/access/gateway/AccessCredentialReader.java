package com.sdp.access.gateway;

import com.sdp.access.AccessApp;
import com.sdp.access.AccessAppStatus;
import com.sdp.access.AccessSecret;
import com.sdp.access.AccessSecretVault;
import com.sdp.access.AccessTime;
import com.sdp.access.IpWhitelist;
import com.sdp.access.gateway.AccessCredential.SigningKey;
import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.persistence.biz.JdbcAccessSecretStore;
import com.sdp.access.persistence.biz.JdbcAccessSecretStore.SealedSecret;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * 网关按应用标识读验签要用的东西。只读：一次按应用标识的点查，一次按应用取还没失效的密钥，然后用主密钥解开。
 *
 * <p>怎么让每次调用验得够快（performance.md 第 2.1 节，受理 P99 不超过 1 秒、每秒一千次以上）：
 * 这个入口是给缓存没命中时用的，不是每次调用都来读库、解密。网关把 {@link AccessCredential} 放在本地缓存里
 * （architecture.md 第 4 节“应用密钥放本地缓存，变更时按版本号失效”），命中时一次调用只算一次 HMAC-SHA256
 * 加一次固定时间的比较（轮换中是两次），都在内存里，微秒级；隔一小段时间或者收到变更通知时用 {@link #versionOf}
 * （一次唯一索引的点查，只取版本号）看要不要重读。停用、改白名单、轮换都会让版本号加 1。
 */
public class AccessCredentialReader {

    private final JdbcAccessAppStore apps;
    private final JdbcAccessSecretStore secrets;
    private final AccessSecretVault vault;
    private final Clock clock;

    public AccessCredentialReader(JdbcAccessAppStore apps, JdbcAccessSecretStore secrets, AccessSecretVault vault,
            Clock clock) {
        this.apps = apps;
        this.secrets = secrets;
        this.vault = vault;
        this.clock = clock;
    }

    /**
     * 按应用标识读。没有这个应用为空。已停用的应用也返回（状态是已停用，没有密钥），网关好区分“没有这个应用”和“停用了”。
     * 已经过了有效期或者并行期的密钥不返回，也不解密。
     */
    public Optional<AccessCredential> find(String appKey) {
        Optional<AccessApp> found = apps.findByAppKey(appKey);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        AccessApp app = found.get();
        List<SigningKey> keys = new ArrayList<>();
        if (app.status() != AccessAppStatus.DISABLED) {
            LocalDateTime now = AccessTime.now(clock);
            for (SealedSecret sealed : secrets.liveSealed(app.appId())) {
                AccessSecret secret = sealed.secret();
                if (!secret.usableAt(now)) {
                    continue;
                }
                byte[] plain = vault.open(app.enterpriseId(), secret.secretId(), secret.seq(), sealed.sealed());
                try {
                    LocalDateTime validUntil = secret.retireAt() != null
                            && secret.retireAt().isBefore(secret.expiresAt()) ? secret.retireAt() : secret.expiresAt();
                    keys.add(new SigningKey(secret.secretId(), AccessSignature.keyOf(plain), validUntil));
                } finally {
                    Arrays.fill(plain, (byte) 0);
                }
            }
        }
        return Optional.of(new AccessCredential(app.appId(), app.appKey(), app.enterpriseId(), app.env(),
                app.sourceSystem(), app.status(), app.version(), app.whitelistEnabled(),
                IpWhitelist.ofStored(app.whitelist()), keys));
    }

    /** 应用现在的版本号；没有这个应用为空。和缓存里的 {@link AccessCredential#version} 不一样就重读。 */
    public Optional<Long> versionOf(String appKey) {
        return apps.versionOf(appKey);
    }
}
