package com.sdp.app.upstream.qualification;

import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.enterprise.qualification.QualificationErrorCode;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 资格前置（AUTH-12、US-U02）：企业没有有效的厂家资格时，上游厂家端只开放资格认证和模拟数据演示看板，
 * 别的接口一律拒绝（3750），前端据此引到资格认证页。
 *
 * <p>默认拒绝：这个应用自己的包（{@value #GATED_PACKAGE}）里的控制器，接口没有标 {@link QualificationExempt} 的都要有效资格，
 * 新加的接口不用记得去加检查。有效是指资格的状态是“已通过”而且没有过有效期，每个请求现查一次（按企业标识点查一行）；
 * 暂停、撤销、到期在下一个请求就生效。
 *
 * <p>它排在登录和权限的检查之后：没有登录、没有权限的请求到不了这里。应用的包以外的控制器（公共组件带进来的接口）
 * 不在这里管。
 */
public class QualificationGateInterceptor implements HandlerInterceptor {

    static final String GATED_PACKAGE = "com.sdp.app.upstream";

    private final ObjectProvider<QualificationScopeQueries> qualifications;

    public QualificationGateInterceptor(ObjectProvider<QualificationScopeQueries> qualifications) {
        this.qualifications = qualifications;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (request.getDispatcherType() != DispatcherType.REQUEST || !(handler instanceof HandlerMethod method)
                || !gated(method)) {
            return true;
        }
        Optional<CurrentUser> user = RequestContext.currentUser();
        if (user.isEmpty() || user.get().side() != PortalSide.UPSTREAM || user.get().enterpriseId() == null) {
            // 不是上游企业的人：能不能进由登录和权限的检查决定，这里不替它放行也不多拦
            return true;
        }
        if (!qualifications.getObject().qualified(user.get().enterpriseId())) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_REQUIRED);
        }
        return true;
    }

    static boolean gated(HandlerMethod method) {
        Class<?> controller = method.getBeanType();
        if (!controller.getPackageName().equals(GATED_PACKAGE)
                && !controller.getPackageName().startsWith(GATED_PACKAGE + ".")) {
            return false;
        }
        return !AnnotatedElementUtils.hasAnnotation(method.getMethod(), QualificationExempt.class)
                && !AnnotatedElementUtils.hasAnnotation(controller, QualificationExempt.class);
    }
}
