package com.sdp.enterprise.status;

import com.sdp.enterprise.status.SectorStatus.ReferrerDisplay;
import com.sdp.enterprise.status.SectorStatus.SubscriberEffect;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 下游企业板块状态变更事件：状态每变一次有一个。结构定稿，写在 backend/README.md 的“企业与购买主体”一节。
 *
 * <p>订阅方要知道的三件事：
 * <ul>
 *   <li>至少一次：同一个事件可能收到不止一次，按 {@code eventId} 去重；</li>
 *   <li>同一家企业的事件按 {@code statusVersion} 从小到大交付；收到版本号不大于已经处理过的，丢掉；</li>
 *   <li>事件里没有企业名称，没有运营写的依据，也没有触发人是谁；要这些去查企业档案和审计。</li>
 * </ul>
 *
 * @param eventId          事件标识
 * @param enterpriseId     企业标识
 * @param transition       发生的转换
 * @param fromStatus       变化前的状态；第一次进入板块时为 null
 * @param toStatus         变化后的状态
 * @param statusVersion    变化后的状态版本号
 * @param occurredAt       状态变化的时间（东八区）
 * @param actorType        哪一方触发的
 * @param pausedBy         变化后“是谁暂停的”，没有时为 null
 * @param coolingOffEndsAt 变化后冷静期结束的时间，没有时为 null
 */
public record SectorStatusChangedEvent(long eventId, long enterpriseId, SectorTransition transition,
        SectorStatus fromStatus, SectorStatus toStatus, long statusVersion, LocalDateTime occurredAt,
        StatusActorType actorType, StatusActorType pausedBy, LocalDateTime coolingOffEndsAt) {

    private static final ZoneOffset OFFSET = ZoneOffset.ofHours(8);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX");

    /** 变化以后上传接口是可用还是拒收。 */
    public boolean uploadAccepted() {
        return toStatus.uploadAccepted();
    }

    public SubscriberEffect subscriberEffect() {
        return toStatus.subscriberEffect();
    }

    public ReferrerDisplay referrerDisplay() {
        return toStatus.referrerDisplay();
    }

    /**
     * 事件跨进程传递时的内容：字段名和顺序就是定稿的结构。标识是字符串（雪花标识超出了 JavaScript 能精确表示的范围），
     * 时间带时区偏移，没有的项是 null 而不是省略。
     */
    public Map<String, Object> toPayload() {
        Map<String, Object> effects = new LinkedHashMap<>();
        effects.put("uploadAccepted", uploadAccepted());
        effects.put("subscriberEffect", subscriberEffect().name());
        effects.put("referrerDisplay", referrerDisplay().name());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", Long.toString(eventId));
        payload.put("enterpriseId", Long.toString(enterpriseId));
        payload.put("transition", transition.name());
        payload.put("fromStatus", fromStatus == null ? null : fromStatus.name());
        payload.put("toStatus", toStatus.name());
        payload.put("statusVersion", statusVersion);
        payload.put("occurredAt", offset(occurredAt));
        payload.put("actorType", actorType.name());
        payload.put("pausedBy", pausedBy == null ? null : pausedBy.name());
        payload.put("coolingOffEndsAt", coolingOffEndsAt == null ? null : offset(coolingOffEndsAt));
        payload.put("effects", effects);
        return payload;
    }

    private static String offset(LocalDateTime time) {
        return TIME.format(OffsetDateTime.of(time, OFFSET));
    }
}
