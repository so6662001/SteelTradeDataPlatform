package com.sdp.app.biz.access;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.access.AccessApp;
import com.sdp.access.AccessAppStatus;
import com.sdp.access.AccessAppView;
import com.sdp.access.AccessDisabledBy;
import com.sdp.access.AccessEnv;
import com.sdp.access.AccessSecretState;
import com.sdp.access.AccessTime;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 运营后台“接入应用与密钥状态”的接口收的和返回的内容（契约里 AccessOps 开头的结构）。
 *
 * <p>平台只看状态：这里没有密钥的任何部分（连末四位都没有），应用标识是打了码的，白名单的内容也不给。
 * 标识一律转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回。
 */
final class AdminAccessViews {

    private AdminAccessViews() {
    }

    /** 契约的 AccessOpsApp。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record AccessOpsAppItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String appId,
            @Schema(requiredMode = RequiredMode.REQUIRED) AccessEnv env,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) String sourceSystem,
            @Schema(requiredMode = RequiredMode.REQUIRED) String sourceSystemName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String appKeyMasked,
            @Schema(requiredMode = RequiredMode.REQUIRED) AccessAppStatus status,
            AccessDisabledBy disabledBy,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean canEnable,
            @Schema(requiredMode = RequiredMode.REQUIRED) AccessSecretState secretState,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate secretExpiresOn,
            LocalDate parallelUntil,
            OffsetDateTime lastCalledAt) {

        static AccessOpsAppItem of(AccessAppView view, AccessSecretState secretState) {
            AccessApp app = view.app();
            boolean canEnable = app.status() == AccessAppStatus.DISABLED
                    && app.disabledBy() == AccessDisabledBy.OPERATOR;
            return new AccessOpsAppItem(String.valueOf(app.appId()), app.env(), app.name(), app.sourceSystem(),
                    app.sourceSystemName(), view.maskedAppKey(), app.status(), app.disabledBy(), canEnable,
                    secretState, view.secretExpiresOn(), view.parallelUntil(),
                    AccessTime.offset(view.lastCalledAt()));
        }
    }

    /** 契约的 AccessOpsAppList。 */
    record AccessOpsAppListView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<AccessOpsAppItem> items) {
    }

    /**
     * 契约的 AccessOpsReasonRequest。原因只在契约里标成必填，这里不加校验：没写、写的是空白、太长都由模块按 3853 拒绝，
     * 页面拿到的是“须写明原因”，不是笼统的“必填字段缺失”。
     */
    record AccessOpsReasonRequest(@Schema(requiredMode = RequiredMode.REQUIRED) String reason) {
    }
}
