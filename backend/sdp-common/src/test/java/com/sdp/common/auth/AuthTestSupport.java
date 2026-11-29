package com.sdp.common.auth;

import com.sdp.common.auth.event.SecurityEvent;
import com.sdp.common.auth.event.SecurityEventListener;
import com.sdp.common.auth.event.SecurityEventType;
import com.sdp.common.context.PortalSide;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/** 测试里共用的小东西：放在内存里的“现在在哪一端”、记下事件的监听器、可以拨的时钟、造账号的方法。 */
public final class AuthTestSupport {

    private AuthTestSupport() {
    }

    /** 放在内存里的 {@link ActivePortalStore}。 */
    public static final class InMemoryActivePortalStore implements ActivePortalStore {

        private final Map<String, PortalSide> sides = new ConcurrentHashMap<>();
        private int reads;

        @Override
        public Optional<PortalSide> find(long enterpriseId, long userId) {
            reads++;
            return Optional.ofNullable(sides.get(enterpriseId + ":" + userId));
        }

        @Override
        public void save(long enterpriseId, long userId, PortalSide side) {
            sides.put(enterpriseId + ":" + userId, side);
        }

        public void clear() {
            sides.clear();
            reads = 0;
        }

        public int size() {
            return sides.size();
        }

        /** 一共查了几次。 */
        public int reads() {
            return reads;
        }
    }

    /** 把收到的事件记下来。 */
    public static final class RecordingListener implements SecurityEventListener {

        private final List<SecurityEvent> events = new CopyOnWriteArrayList<>();

        @Override
        public void onEvent(SecurityEvent event) {
            events.add(event);
        }

        public List<SecurityEvent> events() {
            return events;
        }

        public List<SecurityEvent> ofType(SecurityEventType type) {
            return events.stream().filter(event -> event.type() == type).toList();
        }

        public void clear() {
            events.clear();
        }
    }

    /** 可以拨的时钟：从现在开始，测试里往前（或往回）拨。 */
    public static final class MutableClock extends Clock {

        private final AtomicLong millis = new AtomicLong(System.currentTimeMillis());

        public void advance(Duration duration) {
            millis.addAndGet(duration.toMillis());
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis.get());
        }
    }

    public static LoginAccount upstream(long userId, long enterpriseId, String... roles) {
        return enterprise(userId, enterpriseId, Map.of(PortalSide.UPSTREAM, Set.of(roles)));
    }

    public static LoginAccount downstream(long userId, long enterpriseId, String... roles) {
        return enterprise(userId, enterpriseId, Map.of(PortalSide.DOWNSTREAM, Set.of(roles)));
    }

    public static LoginAccount dual(long userId, long enterpriseId, Set<String> upstreamRoles,
            Set<String> downstreamRoles) {
        Map<PortalSide, Set<String>> sides = new EnumMap<>(PortalSide.class);
        sides.put(PortalSide.UPSTREAM, upstreamRoles);
        sides.put(PortalSide.DOWNSTREAM, downstreamRoles);
        return enterprise(userId, enterpriseId, sides);
    }

    public static LoginAccount platform(long userId, String... roles) {
        return new LoginAccount(userId, "acc" + userId, "测试人员" + userId, null, "测试运营部", null,
                Map.of(PortalSide.PLATFORM, Set.of(roles)));
    }

    public static LoginAccount enterprise(long userId, long enterpriseId, Map<PortalSide, Set<String>> sides) {
        return new LoginAccount(userId, "acc" + userId, "测试人员" + userId, enterpriseId,
                "测试企业" + enterpriseId, "测企" + enterpriseId, sides);
    }
}
