package com.sdp.common.context;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import java.util.Optional;

/**
 * 当前请求的上下文：请求追踪号、登录的人。
 *
 * <p>企业标识、用户、角色一律从这里取，不从请求体、查询参数或请求头取。
 * 追踪号由 {@code RequestIdFilter} 填；登录的人由身份组件在校验登录态以后填。
 * 请求结束时由过滤器清掉。在别的线程里用（异步任务、消息消费）要自己设置和清理。
 */
public final class RequestContext {

    private static final ThreadLocal<String> REQUEST_ID = new ThreadLocal<>();
    private static final ThreadLocal<CurrentUser> USER = new ThreadLocal<>();

    private RequestContext() {
    }

    public static String requestId() {
        return REQUEST_ID.get();
    }

    public static void setRequestId(String requestId) {
        REQUEST_ID.set(requestId);
    }

    public static Optional<CurrentUser> currentUser() {
        return Optional.ofNullable(USER.get());
    }

    public static void setCurrentUser(CurrentUser user) {
        USER.set(user);
    }

    /** 取当前登录的人；没有登录时按“未登录”报错。 */
    public static CurrentUser requireUser() {
        CurrentUser user = USER.get();
        if (user == null) {
            throw new BizException(CommonErrorCode.UNAUTHENTICATED);
        }
        return user;
    }

    /** 取当前登录的人所属的企业；平台运营人员没有所属企业，按“没有权限”报错。 */
    public static long requireEnterpriseId() {
        CurrentUser user = requireUser();
        if (user.enterpriseId() == null) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
        return user.enterpriseId();
    }

    /** 要求当前登录的人属于指定的一端，否则按“没有权限”报错。 */
    public static CurrentUser requireSide(PortalSide side) {
        CurrentUser user = requireUser();
        if (user.side() != side) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
        return user;
    }

    public static void clear() {
        REQUEST_ID.remove();
        USER.remove();
    }
}
