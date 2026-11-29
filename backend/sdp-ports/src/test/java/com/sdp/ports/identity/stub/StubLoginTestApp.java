package com.sdp.ports.identity.stub;

import com.sdp.common.auth.ActivePortalStore;
import com.sdp.common.auth.event.SecurityEvent;
import com.sdp.common.auth.event.SecurityEventListener;
import com.sdp.common.auth.event.SecurityEventType;
import com.sdp.common.context.PortalSide;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * 只给测试用的“业务后台”：应用名是 sdp-biz-api、身份端口配成本地替身，所以登录检查和替身的登录页都会生效。
 * 没有数据库，“现在在哪一端”和审计都放在内存里。
 *
 * <p>不扫描包：登录页的控制器只应该由端口的自动配置登记，扫描到它反而测不出“配成替身才有”。
 */
@SpringBootConfiguration
@EnableAutoConfiguration
public class StubLoginTestApp {

    static final class MemoryStore implements ActivePortalStore {

        private final Map<String, PortalSide> sides = new ConcurrentHashMap<>();

        @Override
        public Optional<PortalSide> find(long enterpriseId, long userId) {
            return Optional.ofNullable(sides.get(enterpriseId + ":" + userId));
        }

        @Override
        public void save(long enterpriseId, long userId, PortalSide side) {
            sides.put(enterpriseId + ":" + userId, side);
        }

        void clear() {
            sides.clear();
        }
    }

    static final class Recorder implements SecurityEventListener {

        private final List<SecurityEvent> events = new CopyOnWriteArrayList<>();

        @Override
        public void onEvent(SecurityEvent event) {
            events.add(event);
        }

        List<SecurityEvent> ofType(SecurityEventType type) {
            return events.stream().filter(event -> event.type() == type).toList();
        }

        void clear() {
            events.clear();
        }
    }

    /** 可以往前拨的时钟：从现在开始。 */
    static final class MutableTestClock extends Clock {

        private final AtomicLong millis = new AtomicLong(System.currentTimeMillis());

        void advance(Duration duration) {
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

    @Bean
    MutableTestClock testClock() {
        return new MutableTestClock();
    }

    @Bean
    MemoryStore memoryStore() {
        return new MemoryStore();
    }

    @Bean
    Recorder recorder() {
        return new Recorder();
    }

    @Bean
    MemoryAuditLogger memoryAuditLogger() {
        return new MemoryAuditLogger();
    }
}
