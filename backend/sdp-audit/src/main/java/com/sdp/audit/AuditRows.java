package com.sdp.audit;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.audit.QueryAuditEntry;
import com.sdp.common.context.RequestContext;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.TreeSet;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 把要记的内容变成审计表的一行：补上时间、请求追踪号、来源地址、由哪个应用写入，各项按列的长度收好。
 */
final class AuditRows {

    /** 平台人员、平台级系统任务、没有登录的主体没有所属企业，enterprise_id 记这个值。 */
    static final long PLATFORM_ENTERPRISE_ID = 0L;

    private final Clock clock;
    private final String appName;

    /**
     * @param clock   取时间用，时区是东八区（审计库的时间列存的是东八区的时间）
     * @param appName 应用名，写进 app_name 列
     */
    AuditRows(Clock clock, String appName) {
        this.clock = clock;
        this.appName = limit(appName == null || appName.isBlank() ? "unknown" : appName, 32);
    }

    /** 当前请求的追踪号和来源地址。动手之前取一次，同一次操作的“结果”行沿用，不依赖写的时候线程上还有没有。 */
    record Origin(String requestId, String clientIp) {

        static Origin current() {
            String ip = "";
            RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
            if (attributes instanceof ServletRequestAttributes servlet) {
                ip = servlet.getRequest().getRemoteAddr();
            }
            return new Origin(limit(RequestContext.requestId(), 64), limit(ip, 45));
        }
    }

    /** 一次操作里会变的那几项内容。 */
    record Content(String objectType, String objectId, Long targetEnterpriseId, String summary, String reason,
            String refNo, AuditValues before, AuditValues after) {
    }

    AuditRow log(long auditId, long opId, AuditOutcome outcome, AuditAction action, AuditActor actor, Content content,
            Origin origin, Integer errorCode, String failureReason) {
        LocalDateTime now = now();
        long enterpriseId = enterpriseOf(actor);
        long target = content.targetEnterpriseId() == null ? enterpriseId : content.targetEnterpriseId();
        return new AuditRow(enterpriseId, now.toLocalDate(), auditId, opId, now, outcome.name(),
                action.category().name(), action.name(), actor.type().name(), actor.side().name(),
                actor.userId() == null ? 0L : actor.userId(), limit(actor.name(), 64),
                rolesOf(actor), target,
                clean(content.objectType()), clean(content.objectId()), clean(content.summary()),
                clean(content.reason()), clean(content.refNo()),
                clean(content.before().toJson()), clean(content.after().toJson()),
                errorCode, failureReason == null ? null : limit(failureReason, 255),
                origin.requestId(), origin.clientIp(), appName);
    }

    QueryAuditRow query(long auditId, AuditActor actor, QueryAuditEntry entry, Origin origin) {
        LocalDateTime now = now();
        return new QueryAuditRow(enterpriseOf(actor), now.toLocalDate(), auditId, now,
                (entry.errorCode() == null ? AuditOutcome.SUCCESS : AuditOutcome.FAILURE).name(),
                entry.channel().name(), entry.includesPrice(), actor.type().name(), actor.side().name(),
                actor.userId() == null ? 0L : actor.userId(), limit(actor.name(), 64),
                rolesOf(actor),
                entry.buyerId() == null ? 0L : entry.buyerId(), clean(entry.memberVersion()), entry.paramVersion(),
                clean(entry.conditions().viewCode()), clean(entry.conditions().toJson()),
                entry.hitCells(), entry.maskedCells(), breakdownJson(entry.maskedBreakdown()),
                entry.exportRows(), clean(entry.exportNo()), entry.errorCode(),
                origin.requestId(), origin.clientIp(), appName);
    }

    private LocalDateTime now() {
        // 审计库的时间列精确到毫秒；先截到毫秒再算摘要，读回来才对得上
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS);
    }

    /** 角色编码按字母顺序排好再接起来：同样的角色每次写出来都一样。 */
    private static String rolesOf(AuditActor actor) {
        return limit(String.join(",", new TreeSet<>(actor.roles())), 255);
    }

    private static long enterpriseOf(AuditActor actor) {
        return actor.enterpriseId() == null ? PLATFORM_ENTERPRISE_ID : actor.enterpriseId();
    }

    private static String breakdownJson(Map<String, Integer> breakdown) {
        if (breakdown.isEmpty()) {
            return "";
        }
        StringBuilder json = new StringBuilder("{");
        breakdown.forEach((reason, cells) -> {
            if (json.length() > 1) {
                json.append(',');
            }
            json.append('"').append(clean(reason).replace("\\", "\\\\").replace("\"", "\\\"")).append("\":")
                    .append(cells);
        });
        return json.append('}').toString();
    }

    private static String limit(String value, int max) {
        String text = clean(value == null ? "" : value.strip());
        return text.length() <= max ? text : clean(text.substring(0, max));
    }

    /**
     * 去掉数据库存不了或者存进去会变样的字符（空字符、落单的代理项）：摘要是按写入前的内容算的，
     * 存进去变了样，读回来就校验不过。
     */
    static String clean(String value) {
        if (value == null) {
            return null;
        }
        StringBuilder cleaned = null;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean bad = c == 0;
            if (Character.isHighSurrogate(c)) {
                if (i + 1 < value.length() && Character.isLowSurrogate(value.charAt(i + 1))) {
                    i++;
                } else {
                    bad = true;
                }
            } else if (Character.isLowSurrogate(c)) {
                bad = true;
            }
            if (bad) {
                if (cleaned == null) {
                    cleaned = new StringBuilder(value);
                }
                cleaned.setCharAt(i, '?');
            }
        }
        return cleaned == null ? value : cleaned.toString();
    }
}
