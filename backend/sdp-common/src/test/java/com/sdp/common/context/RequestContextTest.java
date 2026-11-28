package com.sdp.common.context;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class RequestContextTest {

    @AfterEach
    void clear() {
        RequestContext.clear();
    }

    @Test
    void 没有登录时取当前用户按未登录报错() {
        assertThat(RequestContext.currentUser()).isEmpty();
        assertThatThrownBy(RequestContext::requireUser)
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.UNAUTHENTICATED));
        assertThatThrownBy(RequestContext::requireEnterpriseId)
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.UNAUTHENTICATED));
    }

    @Test
    void 企业端的用户能取到所属企业() {
        RequestContext.setCurrentUser(new CurrentUser(7L, 1001L, PortalSide.DOWNSTREAM, Set.of("ADMIN")));
        assertThat(RequestContext.requireEnterpriseId()).isEqualTo(1001L);
        assertThat(RequestContext.requireUser().hasRole("ADMIN")).isTrue();
        assertThat(RequestContext.requireUser().hasRole("OTHER")).isFalse();
    }

    @Test
    void 平台运营人员没有所属企业_取企业标识按没有权限报错() {
        RequestContext.setCurrentUser(new CurrentUser(1L, null, PortalSide.PLATFORM, Set.of()));
        assertThatThrownBy(RequestContext::requireEnterpriseId)
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
    }

    @Test
    void 换一端访问按没有权限报错() {
        RequestContext.setCurrentUser(new CurrentUser(7L, 1001L, PortalSide.DOWNSTREAM, Set.of()));
        assertThat(RequestContext.requireSide(PortalSide.DOWNSTREAM).userId()).isEqualTo(7L);
        assertThatThrownBy(() -> RequestContext.requireSide(PortalSide.UPSTREAM))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
    }

    @Test
    void 企业端的用户必须有所属企业() {
        assertThatThrownBy(() -> new CurrentUser(7L, null, PortalSide.UPSTREAM, Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 上下文不会带到别的线程() {
        RequestContext.setRequestId("req-0000000000000001");
        RequestContext.setCurrentUser(new CurrentUser(7L, 1001L, PortalSide.DOWNSTREAM, Set.of()));
        boolean leaked = CompletableFuture.supplyAsync(
                () -> RequestContext.requestId() != null || RequestContext.currentUser().isPresent()).join();
        assertThat(leaked).isFalse();
    }

    @Test
    void 清理以后什么都不剩() {
        RequestContext.setRequestId("req-0000000000000001");
        RequestContext.setCurrentUser(new CurrentUser(7L, 1001L, PortalSide.DOWNSTREAM, Set.of()));
        RequestContext.clear();
        assertThat(RequestContext.requestId()).isNull();
        assertThat(RequestContext.currentUser()).isEmpty();
    }
}
