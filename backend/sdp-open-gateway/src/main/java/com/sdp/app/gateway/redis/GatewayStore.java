package com.sdp.app.gateway.redis;

import java.time.Duration;
import java.util.Optional;

/**
 * 网关放在 Redis 里的状态：用过的随机串、幂等键和第一次受理的响应、限流的令牌桶。
 * 几个网关实例共用，所以不能放在各自的内存里。键都带过期时间。
 *
 * <p>Redis 不可用时每个方法都抛 {@link GatewayStoreException}。调用的一方一律按“服务暂不可用”拒绝，不放行：
 * 放行就等于防重放、幂等、限流都失效了。
 */
public interface GatewayStore {

    /** 键不存在就写进去并返回 true；已经有了返回 false，不动原来的值。 */
    boolean putIfAbsent(String key, String value, Duration ttl);

    /** 覆盖写。 */
    void put(String key, String value, Duration ttl);

    Optional<String> get(String key);

    void delete(String key);

    /**
     * 从令牌桶里取一个令牌。桶按每分钟 ratePerMinute 个的速度匀速补，最多攒 capacity 个；时间用 Redis 的时钟，
     * 各网关实例的时钟不齐也不影响。
     */
    RateDecision takeToken(String key, int ratePerMinute, int capacity);

    /**
     * 取令牌的结果。
     *
     * @param allowed          取到了没有
     * @param retryAfterMillis 没取到时，过多久桶里会有一个
     */
    record RateDecision(boolean allowed, long retryAfterMillis) {
    }
}
