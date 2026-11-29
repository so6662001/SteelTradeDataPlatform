package com.sdp.common.auth.event;

import com.sdp.common.context.PortalSide;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 一件需要留痕的事。字段都是标识、编码和简短的说明，不带姓名、企业名称、登录凭据。
 *
 * @param type         哪一类
 * @param occurredAt   发生的时刻
 * @param requestId    请求追踪号
 * @param userId       当事的用户；不知道是谁时（凭据无效）为 null
 * @param account      登录账号；不知道时为 null
 * @param enterpriseId 当事人所属的企业；平台运营人员或不知道时为 null
 * @param side         当时所在的端；不知道时为 null
 * @param roles        当时生效的角色编码
 * @param detail       补充说明，例如要用的功能、要切换到的端、被拒绝的原因。键和值都是简短的文字
 */
public record SecurityEvent(SecurityEventType type, Instant occurredAt, String requestId, Long userId,
                            String account, Long enterpriseId, PortalSide side, Set<String> roles,
                            Map<String, String> detail) {

    public SecurityEvent {
        if (type == null || occurredAt == null) {
            throw new IllegalArgumentException("type、occurredAt 不能为空");
        }
        roles = roles == null ? Set.of() : Set.copyOf(roles);
        detail = detail == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(detail));
    }
}
