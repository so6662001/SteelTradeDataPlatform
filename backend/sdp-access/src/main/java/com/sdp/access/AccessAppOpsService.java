package com.sdp.access;

import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.persistence.biz.JdbcAccessSecretStore;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.error.BizException;
import java.util.List;

/**
 * 平台运营在企业详情里看一家企业的应用与密钥状态，停用、重新启用（PG-O02“接入应用与密钥状态”，US-O02 第 4 条，OP-03）。
 *
 * <p>规则：
 * <ul>
 *   <li>要有“企业管理、名录管理”的权限：看要查看权限，停用、启用要操作权限；</li>
 *   <li>平台看不到密钥的明文，也拿不到密文：这里只有状态、末四位和有效期（原型“密钥明文仅企业可见，平台只能查看状态与停用”）；
 *       平台不能替企业创建应用、轮换密钥、改白名单；</li>
 *   <li>停用、启用必须写原因（3853），留痕里填被操作的企业；看也留一条查询的痕；</li>
 *   <li>平台只能重新启用平台自己停用的应用，企业自己停用的由企业启用（3855）〔自行决定〕。</li>
 * </ul>
 */
public class AccessAppOpsService {

    static final String OBJECT_ENTERPRISE = "ENTERPRISE";

    private static final int MAX_REASON_LENGTH = 200;

    private final AccessAppSupport support;
    private final JdbcAccessAppStore apps;
    private final JdbcAccessSecretStore secrets;

    public AccessAppOpsService(AccessAppSupport support) {
        this.support = support;
        this.apps = support.apps();
        this.secrets = support.secrets();
    }

    /** 一家企业两个环境里的全部应用。企业没有应用时是空清单。 */
    public List<AccessAppView> listOf(long enterpriseId) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.READ);
        support.auditLogger().record(AuditEvent.of(AuditAction.DATA_QUERY)
                .object(OBJECT_ENTERPRISE, enterpriseId).targetEnterprise(enterpriseId)
                .summary("查看下游企业的接入应用与密钥状态").build());
        return support.views(apps.listAll(enterpriseId), secrets.activeAll(enterpriseId));
    }

    /** 页面上“密钥状态”一列：正常、30 日内到期、已过有效期、已停用，按今天算。 */
    public AccessSecretState secretStateOf(AccessAppView view) {
        return AccessSecretState.of(view.app().status(), view.secretExpiresOn(), support.today());
    }

    /** 停用一家企业的一个应用。 */
    public AccessAppView disable(long enterpriseId, long appId, String reason) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
        String reasonText = requireReason(reason);
        AccessApp app = requireApp(enterpriseId, appId);
        return support.view(support.disable(app, AccessDisabledBy.OPERATOR, reasonText, true));
    }

    /** 重新启用平台停用的应用。 */
    public AccessAppView enable(long enterpriseId, long appId, String reason) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
        String reasonText = requireReason(reason);
        AccessApp app = requireApp(enterpriseId, appId);
        AccessAppStateMachine.require(app.status(), AccessAppAction.ENABLE);
        if (app.disabledBy() != AccessDisabledBy.OPERATOR) {
            throw new BizException(AccessErrorCode.ACCESS_DISABLED_BY_ENTERPRISE);
        }
        return support.view(support.enable(app, reasonText, true));
    }

    private AccessApp requireApp(long enterpriseId, long appId) {
        return apps.findOwn(enterpriseId, appId)
                .orElseThrow(() -> new BizException(AccessErrorCode.ACCESS_APP_NOT_FOUND));
    }

    private static String requireReason(String reason) {
        String text = reason == null ? "" : reason.strip();
        if (text.isEmpty() || text.length() > MAX_REASON_LENGTH) {
            throw new BizException(AccessErrorCode.ACCESS_REASON_REQUIRED);
        }
        return text;
    }
}
