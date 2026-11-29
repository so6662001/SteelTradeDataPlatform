package com.sdp.ports.identity.stub;

import com.sdp.common.auth.ActivePortalStore;
import com.sdp.common.auth.event.SecurityEvent;
import com.sdp.common.auth.event.SecurityEventListener;
import com.sdp.common.auth.event.SecurityEventType;
import com.sdp.common.context.PortalSide;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * 只给测试用的“业务后台”：应用名是 sdp-biz-api、身份端口配成本地替身，所以登录检查和替身的登录页都会生效。
 * 没有数据库，“现在在哪一端”放在内存里。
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

    @Bean
    MemoryStore memoryStore() {
        return new MemoryStore();
    }

    @Bean
    Recorder recorder() {
        return new Recorder();
    }
}
