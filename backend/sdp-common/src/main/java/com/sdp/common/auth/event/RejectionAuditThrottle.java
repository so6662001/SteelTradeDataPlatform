package com.sdp.common.auth.event;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalInt;

/**
 * 被拒绝类的事件写进审计之前的限频。
 *
 * <p>为什么要限：凭据验不过、跨站被拒、没有权限这些事，谁都能反复触发（扫接口、拿过期的登录凭据一直刷），
 * 每次都写一行的话，审计库会被写满，而且同一个实例对审计表的写入是一行接一行的，正常操作的留痕会被堵在后面。
 *
 * <p>规则：同一个键在一个时间窗口里只放行第一次；窗口里后面的只计数。窗口过了以后再来的那一次放行，
 * 并把上一个窗口里没有放行的次数带出去，写进那一行，所以审计里看得到“另有多少次没有逐条记”。
 * 每一次事件都还在应用日志（sdp.security）里，那里不限。
 *
 * <p>键的个数有上限：超过以后把最久没有出现的键挤掉。被挤掉的键下次出现时当作第一次放行——只会多记，不会少记；
 * 它身上还没带出去的次数会丢。
 */
final class RejectionAuditThrottle {

    static final Duration DEFAULT_WINDOW = Duration.ofMinutes(1);
    static final int DEFAULT_CAPACITY = 10_000;

    private final Clock clock;
    private final long windowMillis;
    private final Map<String, Slot> slots;

    RejectionAuditThrottle(Clock clock, Duration window, int capacity) {
        if (window.isNegative() || window.isZero() || capacity < 1) {
            throw new IllegalArgumentException("窗口要大于零，键的个数上限至少是 1");
        }
        this.clock = clock;
        this.windowMillis = window.toMillis();
        this.slots = new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Slot> eldest) {
                return size() > capacity;
            }
        };
    }

    /**
     * @return 放行时是“上一次放行以后没有逐条记的次数”；不放行时为空
     */
    synchronized OptionalInt admit(String key) {
        long now = clock.millis();
        Slot slot = slots.get(key);
        if (slot == null) {
            slots.put(key, new Slot(now));
            return OptionalInt.of(0);
        }
        // 时钟往回拨了也当作窗口已过：宁可多记
        if (now - slot.openedAt >= windowMillis || now < slot.openedAt) {
            int carried = slot.suppressed;
            slot.openedAt = now;
            slot.suppressed = 0;
            return OptionalInt.of(carried);
        }
        slot.suppressed = saturatedAdd(slot.suppressed, 1);
        return OptionalInt.empty();
    }

    /**
     * 放行了但是没有写进审计（审计库写不进去）：这一次连同它带着的次数记回去，等下一个窗口放行的那一行带出去。
     * 窗口不重开，所以审计库出问题期间，同一个键在一个窗口里也只会去写一次。
     */
    synchronized void notWritten(String key, int carried) {
        Slot slot = slots.get(key);
        if (slot != null) {
            slot.suppressed = saturatedAdd(slot.suppressed, saturatedAdd(carried, 1));
        }
    }

    synchronized int size() {
        return slots.size();
    }

    private static int saturatedAdd(int a, int b) {
        long sum = (long) a + b;
        return sum > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum;
    }

    private static final class Slot {
        private long openedAt;
        private int suppressed;

        Slot(long openedAt) {
            this.openedAt = openedAt;
        }
    }
}
