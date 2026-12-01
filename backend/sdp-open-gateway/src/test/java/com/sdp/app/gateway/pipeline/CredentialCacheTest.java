package com.sdp.app.gateway.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.AccessAppStatus;
import com.sdp.access.AccessEnv;
import com.sdp.access.gateway.AccessCredential;
import com.sdp.app.gateway.pipeline.GatewayFakes.FakeReader;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

/**
 * 应用密钥的本地缓存：命中时不读库；到了核对间隔只查版本号；版本号变了才重读（architecture.md 第 4 节）。
 */
class CredentialCacheTest {

    private static final long SECOND = 1_000_000_000L;

    private final FakeReader reader = new FakeReader();
    private final AtomicLong nanos = new AtomicLong(1);
    private final CredentialCache cache = new CredentialCache(reader, Duration.ofSeconds(5), nanos::get);

    private AccessCredential put(String appKey, long version, AccessAppStatus status) {
        AccessCredential credential = GatewayFakes.credential(7, appKey, 9_635_010L, AccessEnv.PROD, status, version,
                null, List.of());
        reader.put(credential);
        return credential;
    }

    @Test
    void 第一次读库_之后在核对间隔里都不碰库() {
        AccessCredential stored = put("hyCacheApp01", 1, AccessAppStatus.ENABLED);

        for (int i = 0; i < 1000; i++) {
            assertThat(cache.find("hyCacheApp01")).containsSame(stored);
            nanos.addAndGet(SECOND / 250);
        }

        assertThat(reader.finds).hasValue(1);
        assertThat(reader.versionChecks).hasValue(0);
    }

    @Test
    void 到了核对间隔_只查版本号_没变就接着用原来那份_不重新解密() {
        AccessCredential stored = put("hyCacheApp01", 3, AccessAppStatus.ENABLED);
        cache.find("hyCacheApp01");

        nanos.addAndGet(5 * SECOND);
        assertThat(cache.find("hyCacheApp01")).containsSame(stored);
        nanos.addAndGet(5 * SECOND);
        assertThat(cache.find("hyCacheApp01")).containsSame(stored);

        assertThat(reader.versionChecks).hasValue(2);
        assertThat(reader.finds).hasValue(1);
    }

    @Test
    void 版本号变了_重读() {
        put("hyCacheApp01", 1, AccessAppStatus.ENABLED);
        cache.find("hyCacheApp01");

        AccessCredential disabled = put("hyCacheApp01", 2, AccessAppStatus.DISABLED);
        nanos.addAndGet(5 * SECOND - 1);
        assertThat(cache.find("hyCacheApp01").orElseThrow().enabled()).as("还没到核对的时间，用的是旧的").isTrue();
        nanos.addAndGet(1);
        assertThat(cache.find("hyCacheApp01")).containsSame(disabled);

        assertThat(reader.finds).hasValue(2);
    }

    @Test
    void 库里没有的应用标识也记一小会儿_不让乱编的标识反复打库() {
        for (int i = 0; i < 100; i++) {
            assertThat(cache.find("hyNoSuchApp001")).isEmpty();
        }
        assertThat(reader.finds).hasValue(1);

        // 过了这一小会儿再来，重新查；这时候应用建好了就能读到
        put("hyNoSuchApp001", 1, AccessAppStatus.ENABLED);
        nanos.addAndGet(5 * SECOND);
        assertThat(cache.find("hyNoSuchApp001")).isPresent();
        assertThat(reader.finds).hasValue(2);
    }

    @Test
    void 应用被删了_核对版本号时查不到_当成没有() {
        put("hyCacheApp01", 1, AccessAppStatus.ENABLED);
        cache.find("hyCacheApp01");

        reader.apps.clear();
        nanos.addAndGet(5 * SECOND);

        assertThat(cache.find("hyCacheApp01")).isEmpty();
    }

    @Test
    void 核对版本号时库不可用_抛异常_不拿缓存里的旧值顶上() {
        put("hyCacheApp01", 1, AccessAppStatus.ENABLED);
        cache.find("hyCacheApp01");

        reader.down = true;
        nanos.addAndGet(5 * SECOND);
        assertThatThrownBy(() -> cache.find("hyCacheApp01")).isInstanceOf(DataAccessException.class);

        // 库回来以后照常
        reader.down = false;
        assertThat(cache.find("hyCacheApp01")).isPresent();
    }

    @Test
    void 没有主密钥来源_每次取都抛_不返回任何应用() {
        CredentialCache none = new CredentialCache(null, Duration.ofSeconds(5));

        assertThat(none.available()).isFalse();
        assertThat(cache.available()).isTrue();
        assertThatThrownBy(() -> none.find("hyCacheApp01")).isInstanceOf(CredentialCache.MasterKeyMissing.class);
    }

    @Test
    void 乱编的应用标识再多_缓存也不会一直涨() {
        for (int i = 0; i < 120_000; i++) {
            cache.find("hyFake" + i);
        }
        put("hyCacheApp01", 1, AccessAppStatus.ENABLED);
        assertThat(cache.find("hyCacheApp01")).isPresent();
        assertThat(cache.size()).isLessThanOrEqualTo(50_000);
    }
}
