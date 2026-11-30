package com.sdp.app.downstream.access;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.access.AccessApp;
import com.sdp.access.AccessAppService;
import com.sdp.access.AccessAppService.Issued;
import com.sdp.access.AccessAppStatus;
import com.sdp.access.AccessAppSupport;
import com.sdp.access.AccessAppView;
import com.sdp.access.AccessCallLog;
import com.sdp.access.AccessDisabledBy;
import com.sdp.access.AccessEnv;
import com.sdp.access.AccessQuota;
import com.sdp.access.AccessTime;
import com.sdp.access.IpWhitelist;
import com.sdp.common.paging.KeysetPage;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 下游经销端“ERP 接口接入”页的接口收的和返回的内容（契约里 Access 开头的结构），和把模块里的对象转成它们的办法。
 *
 * <p>标识一律转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回。枚举直接用模块里的：
 * 模块里加了取值而契约没跟上，契约一致性测试会失败。
 *
 * <p>请求里的字段只要求“有”（没有报 2002）；写得对不对由模块按业务规则拒绝（3844 至 3852），页面拿到的是具体哪里不对。
 * 密钥的完整内容只出现在 {@link AccessAppIssuedView} 里，别的结构里只有开头和末四位。
 */
final class DownstreamAccessViews {

    private DownstreamAccessViews() {
    }

    /** 契约的 AccessApp。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record AccessAppItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String appId,
            @Schema(requiredMode = RequiredMode.REQUIRED) AccessEnv env,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) String sourceSystem,
            @Schema(requiredMode = RequiredMode.REQUIRED) String sourceSystemName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String appKey,
            @Schema(requiredMode = RequiredMode.REQUIRED) AccessAppStatus status,
            AccessDisabledBy disabledBy,
            @Schema(requiredMode = RequiredMode.REQUIRED) String secretPrefix,
            @Schema(requiredMode = RequiredMode.REQUIRED) String secretTail,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate secretExpiresOn,
            LocalDate parallelUntil,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean whitelistEnabled,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> whitelist,
            OffsetDateTime lastCalledAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime createdAt) {

        static AccessAppItem of(AccessAppView view) {
            AccessApp app = view.app();
            return new AccessAppItem(String.valueOf(app.appId()), app.env(), app.name(), app.sourceSystem(),
                    app.sourceSystemName(), app.appKey(), app.status(), app.disabledBy(), view.secretPrefix(),
                    view.secret().tail(), view.secretExpiresOn(), view.parallelUntil(), app.whitelistEnabled(),
                    app.whitelist(), AccessTime.offset(view.lastCalledAt()), AccessTime.offset(app.createdAt()));
        }
    }

    /** 契约的 AccessQuota。 */
    record AccessQuotaView(
            @Schema(requiredMode = RequiredMode.REQUIRED) int ratePerMinute,
            @Schema(requiredMode = RequiredMode.REQUIRED) int batchMaxRows) {
    }

    /** 契约的 AccessAppList。 */
    record AccessAppListView(
            @Schema(requiredMode = RequiredMode.REQUIRED) AccessEnv env,
            @Schema(requiredMode = RequiredMode.REQUIRED) String secretPrefix,
            @Schema(requiredMode = RequiredMode.REQUIRED) AccessQuotaView quota,
            @Schema(requiredMode = RequiredMode.REQUIRED) int defaultParallelDays,
            @Schema(requiredMode = RequiredMode.REQUIRED) int minParallelDays,
            @Schema(requiredMode = RequiredMode.REQUIRED) int maxParallelDays,
            @Schema(requiredMode = RequiredMode.REQUIRED) int maxApps,
            @Schema(requiredMode = RequiredMode.REQUIRED) int maxWhitelistEntries,
            @Schema(requiredMode = RequiredMode.REQUIRED) int logRetentionDays,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<AccessAppItem> items) {

        static AccessAppListView of(AccessEnv env, List<AccessAppView> apps, AccessQuota quota,
                int defaultParallelDays) {
            return new AccessAppListView(env, env.secretPrefix(),
                    new AccessQuotaView(quota.ratePerMinute(), quota.batchMaxRows()), defaultParallelDays,
                    AccessAppService.MIN_PARALLEL_DAYS, AccessAppService.MAX_PARALLEL_DAYS,
                    AccessAppService.MAX_APPS_PER_ENV, IpWhitelist.MAX_ENTRIES,
                    AccessAppSupport.CALL_LOG_RETENTION_DAYS, apps.stream().map(AccessAppItem::of).toList());
        }
    }

    /** 契约的 AccessAppCreateRequest。 */
    record AccessAppCreateRequest(@NotNull AccessEnv env, @NotNull String name, @NotNull String sourceSystem,
            @NotNull String sourceSystemName, @NotNull Integer validityYears) {
    }

    /** 契约的 AccessAppRotateRequest。 */
    record AccessAppRotateRequest(Integer parallelDays) {
    }

    /** 契约的 AccessWhitelistRequest。 */
    record AccessWhitelistRequest(@NotNull Boolean enabled, @NotNull List<String> entries) {
    }

    /** 契约的 AccessAppIssued。secret 是密钥的完整内容，只在创建和轮换的这一次返回。 */
    record AccessAppIssuedView(
            @Schema(requiredMode = RequiredMode.REQUIRED) AccessAppItem app,
            @Schema(requiredMode = RequiredMode.REQUIRED) String secret) {

        static AccessAppIssuedView of(Issued issued) {
            return new AccessAppIssuedView(AccessAppItem.of(issued.app()), issued.secret().reveal());
        }

        /** 不输出密钥：这个对象万一被打进日志，里面不能有明文。 */
        @Override
        public String toString() {
            return "AccessAppIssuedView{appId=" + app.appId() + ", secret=****}";
        }
    }

    /** 契约的 AccessCallLog。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record AccessCallLogItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String callId,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime calledAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) String sourceSystem,
            @Schema(requiredMode = RequiredMode.REQUIRED) String api,
            String batchNo,
            Integer rowCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int httpStatus,
            @Schema(requiredMode = RequiredMode.REQUIRED) int resultCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String resultMessage,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean success,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> hintCodes,
            @Schema(requiredMode = RequiredMode.REQUIRED) int durationMs,
            @Schema(requiredMode = RequiredMode.REQUIRED) String requestId) {

        static AccessCallLogItem of(AccessCallLog log) {
            return new AccessCallLogItem(String.valueOf(log.callId()), AccessTime.offset(log.calledAt()),
                    log.sourceSystem(), log.api(), log.batchNo(), log.rowCount(), log.httpStatus(), log.resultCode(),
                    log.resultMessage(), log.success(), log.hintCodes(), log.durationMs(), log.requestId());
        }
    }

    /** 契约的 AccessCallLogPage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record AccessCallLogPageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<AccessCallLogItem> items,
            String nextCursor) {

        static AccessCallLogPageView of(KeysetPage<AccessCallLog> page) {
            return new AccessCallLogPageView(page.items().stream().map(AccessCallLogItem::of).toList(),
                    page.nextCursor());
        }
    }
}
