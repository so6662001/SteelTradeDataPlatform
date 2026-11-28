package com.sdp.ports.support;

import com.sdp.common.error.BizException;
import com.sdp.ports.PortErrorCode;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 替身用的幂等登记：幂等键 → 请求内容和产生的对象标识。
 *
 * <p>同一个键、同样的内容再来一次，不重复执行，返回第一次产生的对象的标识；同一个键、内容不同，
 * 报 {@link PortErrorCode#IDEMPOTENCY_KEY_CONFLICT}。执行失败（抛异常）的不登记，可以用同一个键重试。
 * 调用方要自己保证同步（替身的方法都是 synchronized 的）。
 */
public final class StubIdempotency {

    private record Entry(Object fingerprint, String resultId) {
    }

    private final Map<String, Entry> entries = new HashMap<>();

    public String execute(String idempotencyKey, Object fingerprint, Supplier<String> action) {
        Entry existing = entries.get(idempotencyKey);
        if (existing != null) {
            if (!existing.fingerprint().equals(fingerprint)) {
                throw new BizException(PortErrorCode.IDEMPOTENCY_KEY_CONFLICT);
            }
            return existing.resultId();
        }
        String resultId = action.get();
        entries.put(idempotencyKey, new Entry(fingerprint, resultId));
        return resultId;
    }

    public boolean contains(String idempotencyKey) {
        return entries.containsKey(idempotencyKey);
    }

    public void clear() {
        entries.clear();
    }
}
