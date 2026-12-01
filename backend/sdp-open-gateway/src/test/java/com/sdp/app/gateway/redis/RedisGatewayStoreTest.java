package com.sdp.app.gateway.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.app.gateway.redis.GatewayStore.RateDecision;
import com.sdp.app.gateway.redis.RedisClient.RedisErrorReply;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Redis 存储里不连 Redis 也能查的几件事（Redis 用替身）：脚本缓存没了怎么办、Redis 返回错误时怎么报。
 * 连真的 Redis 的是 RedisGatewayStoreIT。
 */
class RedisGatewayStoreTest {

    private final List<String> commands = new ArrayList<>();

    @Test
    void Redis重启过脚本缓存没了_带着脚本再执行一次_结果照常() {
        RedisGatewayStore store = new RedisGatewayStore(args -> {
            commands.add(args[0]);
            if (args[0].equals("EVALSHA")) {
                throw new RedisErrorReply("NOSCRIPT No matching script. Please use EVAL.");
            }
            assertThat(args[1]).isEqualTo(RedisGatewayStore.TOKEN_BUCKET);
            assertThat(args).containsSequence("1", "it:gw:unit:rate", "1200", "20");
            return List.of(0L, 37L);
        });

        RateDecision decision = store.takeToken("it:gw:unit:rate", 1200, 20);

        assertThat(commands).containsExactly("EVALSHA", "EVAL");
        assertThat(decision).isEqualTo(new RateDecision(false, 37));
    }

    @Test
    void 脚本已经在缓存里_只发一条命令() {
        RedisGatewayStore store = new RedisGatewayStore(args -> {
            commands.add(args[0]);
            return List.of(1L, 0L);
        });

        assertThat(store.takeToken("it:gw:unit:rate", 60, 1)).isEqualTo(new RateDecision(true, 0));
        assertThat(commands).containsExactly("EVALSHA");
    }

    @Test
    void Redis返回别的错误_报GatewayStoreException_不把Redis的原话带出去() {
        RedisGatewayStore store = new RedisGatewayStore(args -> {
            throw new RedisErrorReply("ERR something about key it:gw:unit:secret-looking-key");
        });

        assertThatThrownBy(() -> store.takeToken("it:gw:unit:rate", 60, 1)).isInstanceOf(GatewayStoreException.class)
                .hasMessageNotContaining("secret-looking");
        assertThatThrownBy(() -> store.putIfAbsent("k", "v", Duration.ofSeconds(1)))
                .isInstanceOf(GatewayStoreException.class).hasMessageNotContaining("secret-looking");
        assertThatThrownBy(() -> store.get("k")).isInstanceOf(GatewayStoreException.class);
        assertThatThrownBy(() -> store.put("k", "v", Duration.ofSeconds(1))).isInstanceOf(GatewayStoreException.class);
        assertThatThrownBy(() -> store.delete("k")).isInstanceOf(GatewayStoreException.class);
    }

    @Test
    void 过期时间按毫秒带给Redis_不存在才写用的是NX() {
        RedisGatewayStore store = new RedisGatewayStore(args -> {
            commands.add(String.join(" ", args));
            return args[0].equals("SET") ? "OK" : null;
        });

        assertThat(store.putIfAbsent("k1", "v", Duration.ofMinutes(11))).isTrue();
        store.put("k2", "v", Duration.ofHours(24));

        assertThat(commands).containsExactly("SET k1 v NX PX 660000", "SET k2 v PX 86400000");
    }

    @Test
    void 不存在才写_Redis说没写进去_返回false() {
        RedisGatewayStore store = new RedisGatewayStore(args -> null);
        assertThat(store.putIfAbsent("k1", "v", Duration.ofMinutes(1))).isFalse();
    }
}
