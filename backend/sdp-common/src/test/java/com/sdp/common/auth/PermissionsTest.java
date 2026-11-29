package com.sdp.common.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class PermissionsTest {

    @AfterEach
    void clear() {
        RequestContext.clear();
    }

    @Test
    void 没有登录_判断是没有_要求时报1101() {
        assertThat(Permissions.has(Feature.UP_DASHBOARD, AccessLevel.READ)).isFalse();
        assertThat(Permissions.currentRoles()).isEmpty();
        assertThatThrownBy(() -> Permissions.require(Feature.UP_DASHBOARD, AccessLevel.READ))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.UNAUTHENTICATED));
    }

    @Test
    void 有权限点的通过_没有的报1102() {
        RequestContext.setCurrentUser(new CurrentUser(1L, 100L, PortalSide.UPSTREAM, Set.of("UP_READONLY")));
        assertThat(Permissions.has(Feature.UP_DASHBOARD, AccessLevel.READ)).isTrue();
        assertThat(Permissions.require(Feature.UP_DASHBOARD, AccessLevel.READ).userId()).isEqualTo(1L);
        assertThat(Permissions.has(Feature.UP_DASHBOARD, AccessLevel.OPERATE)).isFalse();
        assertThatThrownBy(() -> Permissions.require(Feature.UP_EXPORT, AccessLevel.OPERATE))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
    }

    @Test
    void 功能不在当前所在的端_有同名的角色也不行() {
        // 上下文里的角色编码被人塞进了别的端的角色：不属于当前这一端的不算
        RequestContext.setCurrentUser(new CurrentUser(1L, 100L, PortalSide.DOWNSTREAM,
                Set.of("DN_READONLY", "UP_ADMIN", "OP_SUPER")));
        assertThat(Permissions.has(Feature.UP_DASHBOARD, AccessLevel.READ)).isFalse();
        assertThat(Permissions.has(Feature.OP_WORKBENCH, AccessLevel.READ)).isFalse();
        assertThat(Permissions.has(Feature.DN_WORKBENCH, AccessLevel.READ)).isTrue();
        assertThat(Permissions.currentRoles()).containsExactly(Role.DN_READONLY);
    }

    @Test
    void 限定了动作的功能要指明动作() {
        RequestContext.setCurrentUser(new CurrentUser(1L, null, PortalSide.PLATFORM, Set.of("OP_AUDITOR")));
        assertThat(Permissions.has(Feature.OP_PRICE_CONTROL, AccessLevel.OPERATE, FeatureAction.REVIEW)).isTrue();
        assertThat(Permissions.has(Feature.OP_PRICE_CONTROL, AccessLevel.OPERATE, FeatureAction.APPLY)).isFalse();
        assertThat(Permissions.has(Feature.OP_PRICE_CONTROL, AccessLevel.OPERATE)).isFalse();
    }
}
