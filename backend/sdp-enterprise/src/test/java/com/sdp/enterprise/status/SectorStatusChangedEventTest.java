package com.sdp.enterprise.status;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sdp.enterprise.RepoFiles;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 事件结构是定稿的：字段名、顺序、取值的写法都锁在这里，改了要同时改 backend/README.md 并告诉订阅方。
 */
class SectorStatusChangedEventTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 29, 10, 0, 0, 120_000_000);

    @Test
    void 事件内容的字段名和顺序是定稿的() throws JsonProcessingException {
        SectorStatusChangedEvent event = new SectorStatusChangedEvent(7300000000000000001L, 9_530_001L,
                SectorTransition.REQUEST_EXIT, SectorStatus.PAUSED, SectorStatus.EXITING, 4, AT,
                StatusActorType.ENTERPRISE, StatusActorType.OPERATOR, AT.plusDays(7));

        assertThat(new ObjectMapper().writeValueAsString(event.toPayload())).isEqualTo("{"
                + "\"eventId\":\"7300000000000000001\","
                + "\"enterpriseId\":\"9530001\","
                + "\"transition\":\"REQUEST_EXIT\","
                + "\"fromStatus\":\"PAUSED\","
                + "\"toStatus\":\"EXITING\","
                + "\"statusVersion\":4,"
                + "\"occurredAt\":\"2026-11-29T10:00:00.120+08:00\","
                + "\"actorType\":\"ENTERPRISE\","
                + "\"pausedBy\":\"OPERATOR\","
                + "\"coolingOffEndsAt\":\"2026-12-06T10:00:00.120+08:00\","
                + "\"effects\":{\"uploadAccepted\":false,\"subscriberEffect\":\"QUOTA_FROZEN\","
                + "\"referrerDisplay\":\"PAUSED\"}}");
    }

    @Test
    void 没有的项是null_不省略() {
        SectorStatusChangedEvent event = new SectorStatusChangedEvent(1L, 9_530_001L, SectorTransition.ADMIT, null,
                SectorStatus.ONBOARDING, 1, AT, StatusActorType.SYSTEM, null, null);

        Map<String, Object> payload = event.toPayload();

        assertThat(payload).containsKeys("fromStatus", "pausedBy", "coolingOffEndsAt");
        assertThat(payload.get("fromStatus")).isNull();
        assertThat(payload.get("pausedBy")).isNull();
        assertThat(payload.get("coolingOffEndsAt")).isNull();
        assertThat(payload.keySet()).containsExactly("eventId", "enterpriseId", "transition", "fromStatus", "toStatus",
                "statusVersion", "occurredAt", "actorType", "pausedBy", "coolingOffEndsAt", "effects");
    }

    @Test
    void 三项影响跟着变化后的状态走_和SM04状态表一致() {
        for (SectorStatus to : SectorStatus.values()) {
            SectorStatusChangedEvent event = new SectorStatusChangedEvent(1L, 9_530_001L, SectorTransition.ADMIT,
                    null, to, 1, AT, StatusActorType.SYSTEM, null, null);

            assertThat(event.uploadAccepted()).isEqualTo(to.uploadAccepted());
            assertThat(event.subscriberEffect()).isEqualTo(to.subscriberEffect());
            assertThat(event.referrerDisplay()).isEqualTo(to.referrerDisplay());
        }
    }

    @Test
    void 事件里没有企业名称_依据_触发人是谁() {
        assertThat(SectorStatusChangedEvent.class.getRecordComponents())
                .extracting(component -> component.getName())
                .doesNotContain("reason", "actorUserId", "enterpriseName", "name");
    }

    @Test
    void README里写的事件结构和代码一致() {
        String readme = RepoFiles.read("backend/README.md");
        int from = readme.indexOf("## 企业与购买主体");
        assertThat(from).as("backend/README.md 要有“企业与购买主体”一节").isPositive();
        String section = readme.substring(from);

        SectorStatusChangedEvent event = new SectorStatusChangedEvent(1L, 9_530_001L, SectorTransition.ADMIT, null,
                SectorStatus.ONBOARDING, 1, AT, StatusActorType.SYSTEM, null, null);
        for (String field : event.toPayload().keySet()) {
            assertThat(section).as("README 的事件结构表要有 " + field).contains("`" + field + "`");
        }
        for (String field : new String[] {"effects.uploadAccepted", "effects.subscriberEffect",
                "effects.referrerDisplay"}) {
            assertThat(section).contains("`" + field + "`");
        }
        for (SectorTransition transition : SectorTransition.values()) {
            assertThat(section).contains("`" + transition.name() + "`");
        }
        for (SectorStatus status : SectorStatus.values()) {
            assertThat(section).contains("`" + status.name() + "`");
        }
    }
}
