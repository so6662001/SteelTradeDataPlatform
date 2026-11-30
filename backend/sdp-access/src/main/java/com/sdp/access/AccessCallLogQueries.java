package com.sdp.access;

import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.persistence.biz.JdbcAccessCallLogStore;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * 企业看自己的接口调用日志（US-D06 第 4 条，PG-D02“接口调用日志”）。
 *
 * <p>规则：
 * <ul>
 *   <li>要有“应用与密钥、IP 白名单、沙箱、调用日志”的查看权限；企业只取登录态里的；</li>
 *   <li>正式环境和沙箱环境分开看，必须指明看哪个环境；</li>
 *   <li>只能看保留期内的（{@link AccessAppSupport#CALL_LOG_RETENTION_DAYS} 天，原型“保留近 30 天”），日期范围固定是
 *       今天往回这么多天，不接受传入；</li>
 *   <li>可以按来源系统、按成功或失败筛选；新的在前，键集翻页。</li>
 * </ul>
 * 批次的逐行处理结果不在这里，在上传的任务里。
 */
public class AccessCallLogQueries {

    public static final int MAX_PAGE_SIZE = 100;

    private final JdbcAccessCallLogStore logs;
    private final JdbcAccessAppStore apps;
    private final Clock clock;

    public AccessCallLogQueries(JdbcAccessCallLogStore logs, JdbcAccessAppStore apps, Clock clock) {
        this.logs = logs;
        this.apps = apps;
        this.clock = clock;
    }

    /**
     * @param sourceSystem 只看这个来源系统的；不限为 null
     * @param success      只看成功的（true）或失败的（false）；不限为 null
     * @param cursor       上一页给的游标；第一页为 null
     */
    public KeysetPage<AccessCallLog> page(AccessEnv env, String sourceSystem, Boolean success, String cursor,
            int pageSize) {
        CurrentUser user = Permissions.require(Feature.DN_API_ACCESS, AccessLevel.READ);
        if (user.enterpriseId() == null || env == null || pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new BizException(AccessErrorCode.ACCESS_LOG_FILTER_INVALID);
        }
        long enterpriseId = user.enterpriseId();
        Long appId = null;
        String source = sourceSystem == null || sourceSystem.isBlank() ? null : sourceSystem.strip();
        if (source != null) {
            // 一个环境里一个来源系统只有一个应用。这家企业在这个环境里没有这个来源系统的应用，就不会有它的日志
            appId = apps.list(enterpriseId, env).stream().filter(app -> app.sourceSystem().equals(source))
                    .map(AccessApp::appId).findFirst().orElse(null);
            if (appId == null) {
                return new KeysetPage<>(List.of(), null);
            }
        }
        LocalDate today = AccessTime.now(clock).toLocalDate();
        LocalDate from = today.minusDays(AccessAppSupport.CALL_LOG_RETENTION_DAYS);
        List<Object> after = cursor == null || cursor.isBlank() ? null
                : KeysetCursor.decode(cursor, LocalDate.class, Long.class);
        List<AccessCallLog> rows = logs.list(enterpriseId, env, from, today, appId, success, after,
                JdbcAccessCallLogStore.ORDER.fetchSize(pageSize));
        return JdbcAccessCallLogStore.ORDER.page(rows, pageSize, row -> List.of(row.callDate(), row.callId()));
    }
}
