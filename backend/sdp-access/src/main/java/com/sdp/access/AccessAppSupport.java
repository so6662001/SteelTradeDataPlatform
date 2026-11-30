package com.sdp.access;

import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.persistence.biz.JdbcAccessCallLogStore;
import com.sdp.access.persistence.biz.JdbcAccessSecretStore;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.error.BizException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 企业自己、平台运营、到时间执行的任务三方共用的那部分：停用、重新启用、并行期结束，以及把应用拼成给页面看的样子。
 * 权限由调用它的三个服务各自检查，这里不查。
 *
 * <p>每个动作的顺序都一样：先按状态机看这条转换有没有（没有报 3841）；再留痕；然后在一个业务库事务里
 * 带条件地改应用的状态（状态或版本号已经不是读到的那个报 3842）、改密钥、通知订阅方。
 */
public final class AccessAppSupport {

    /** 审计里的对象类型。对象标识是应用的内部标识，密钥只以编号出现在前后值里。 */
    public static final String OBJECT_APP = "ACCESS_APP";

    /** 页面上“最近调用时间”往回看多少天：调用日志只保留这么久（原型“保留近 30 天”）。 */
    public static final int CALL_LOG_RETENTION_DAYS = 30;

    private final JdbcAccessAppStore apps;
    private final JdbcAccessSecretStore secrets;
    private final JdbcAccessCallLogStore callLogs;
    private final TransactionOperations bizTransaction;
    private final AuditLogger auditLogger;
    private final List<AccessAppListener> listeners;
    private final Clock clock;

    public AccessAppSupport(JdbcAccessAppStore apps, JdbcAccessSecretStore secrets, JdbcAccessCallLogStore callLogs,
            TransactionOperations bizTransaction, AuditLogger auditLogger, List<AccessAppListener> listeners,
            Clock clock) {
        this.apps = apps;
        this.secrets = secrets;
        this.callLogs = callLogs;
        this.bizTransaction = bizTransaction;
        this.auditLogger = auditLogger;
        this.listeners = List.copyOf(listeners);
        this.clock = clock;
    }

    JdbcAccessAppStore apps() {
        return apps;
    }

    JdbcAccessSecretStore secrets() {
        return secrets;
    }

    TransactionOperations bizTransaction() {
        return bizTransaction;
    }

    AuditLogger auditLogger() {
        return auditLogger;
    }

    LocalDateTime now() {
        return AccessTime.now(clock);
    }

    LocalDate today() {
        return now().toLocalDate();
    }

    /**
     * 停用（启用 → 已停用，轮换中 → 已停用）。停用以后密钥立即失效：网关看到状态是已停用就拒绝。
     * 从轮换中停用的，并行期当场结束，旧密钥失效并清掉密文；重新启用以后只有新密钥能用〔自行决定〕。
     *
     * @param operatorTarget 平台运营操作时填 true：留痕里写明被操作的企业
     */
    AccessApp disable(AccessApp app, AccessDisabledBy by, String reason, boolean operatorTarget) {
        AccessAppStatus to = AccessAppStateMachine.require(app.status(), AccessAppAction.DISABLE);
        AuditEvent.Builder event = AuditEvent.of(AuditAction.KEY_DISABLE).object(OBJECT_APP, app.appId())
                .summary("停用应用").reason(reason);
        if (operatorTarget) {
            event.targetEnterprise(app.enterpriseId());
        }
        return auditLogger.call(event.build(), op -> {
            LocalDateTime now = now();
            AccessApp after = bizTransaction.execute(tx -> {
                if (!apps.changeStatus(app, to, null, by, now)) {
                    throw new BizException(AccessErrorCode.ACCESS_APP_STATUS_CONFLICT);
                }
                if (app.status() == AccessAppStatus.ROTATING) {
                    secrets.retire(app.appId(), now);
                }
                return publish(AccessAppEvent.Type.DISABLED, app.appId(), now);
            });
            op.before(statusValues(app));
            op.after(statusValues(after));
            return after;
        });
    }

    /** 重新启用（已停用 → 启用）。原来的密钥接着用。谁停用的谁启用，由调用方先检查。 */
    AccessApp enable(AccessApp app, String reason, boolean operatorTarget) {
        AccessAppStatus to = AccessAppStateMachine.require(app.status(), AccessAppAction.ENABLE);
        AuditEvent.Builder event = AuditEvent.of(AuditAction.KEY_ENABLE).object(OBJECT_APP, app.appId())
                .summary("重新启用应用").reason(reason);
        if (operatorTarget) {
            event.targetEnterprise(app.enterpriseId());
        }
        return auditLogger.call(event.build(), op -> {
            LocalDateTime now = now();
            AccessApp after = bizTransaction.execute(tx -> {
                if (!apps.changeStatus(app, to, null, null, now)) {
                    throw new BizException(AccessErrorCode.ACCESS_APP_STATUS_CONFLICT);
                }
                return publish(AccessAppEvent.Type.ENABLED, app.appId(), now);
            });
            op.before(statusValues(app));
            op.after(statusValues(after));
            return after;
        });
    }

    /**
     * 并行期结束（轮换中 → 启用）：旧密钥失效，密文清掉。由到时间执行的任务调用，调用方已经指定了系统任务的身份。
     * 应用在这期间被别的操作改了（例如被停用）报 3842，留痕里记成失败。
     */
    AccessApp finishRotation(AccessApp app) {
        AccessAppStatus to = AccessAppStateMachine.require(app.status(), AccessAppAction.FINISH_ROTATION);
        AuditEvent event = AuditEvent.of(AuditAction.KEY_ROTATE).object(OBJECT_APP, app.appId())
                .targetEnterprise(app.enterpriseId()).summary("并行期结束，旧密钥失效").build();
        return auditLogger.call(event, op -> {
            LocalDateTime now = now();
            AccessApp after = bizTransaction.execute(tx -> {
                if (!apps.changeStatus(app, to, null, null, now)) {
                    throw new BizException(AccessErrorCode.ACCESS_APP_STATUS_CONFLICT);
                }
                secrets.retire(app.appId(), now);
                return publish(AccessAppEvent.Type.ROTATION_FINISHED, app.appId(), now);
            });
            op.before(statusValues(app));
            op.after(statusValues(after));
            return after;
        });
    }

    /** 在改应用的事务里调用：读回改完的应用，告诉订阅方。 */
    AccessApp publish(AccessAppEvent.Type type, long appId, LocalDateTime now) {
        AccessApp app = apps.find(appId).orElseThrow(() -> new BizException(AccessErrorCode.ACCESS_APP_NOT_FOUND));
        AccessAppEvent event = new AccessAppEvent(type, app.appId(), app.enterpriseId(), app.env(), app.appKey(),
                app.status(), app.version(), now);
        listeners.forEach(listener -> listener.onAppEvent(event));
        return app;
    }

    static AuditValues statusValues(AccessApp app) {
        AuditValues.Builder values = AuditValues.builder().put("应用标识", app.appKey()).put("环境", app.env())
                .put("状态", app.status()).put("版本号", app.version());
        if (app.rotationEndsAt() != null) {
            values.put("并行期到", app.rotationEndsAt());
        }
        if (app.disabledBy() != null) {
            values.put("停用方", app.disabledBy());
        }
        return values.build();
    }

    /** 把一批应用拼成给页面看的样子：配上现行的那把密钥（没有明文）和保留期内最近一次调用的时间。 */
    List<AccessAppView> views(List<AccessApp> list, List<AccessSecret> activeSecrets) {
        Map<Long, AccessSecret> byApp = new HashMap<>();
        activeSecrets.forEach(secret -> byApp.put(secret.appId(), secret));
        LocalDate today = today();
        LocalDate from = today.minusDays(CALL_LOG_RETENTION_DAYS);
        List<AccessAppView> views = new ArrayList<>();
        for (AccessApp app : list) {
            LocalDateTime lastCalledAt = callLogs.lastCalledAt(app.enterpriseId(), app.appId(), from, today)
                    .orElse(null);
            views.add(new AccessAppView(app, byApp.get(app.appId()), lastCalledAt));
        }
        return views;
    }

    AccessAppView view(AccessApp app) {
        AccessSecret active = secrets.listByApp(app.appId()).stream()
                .filter(secret -> secret.status() == AccessSecretStatus.ACTIVE).findFirst().orElse(null);
        return views(List.of(app), active == null ? List.of() : List.of(active)).get(0);
    }
}
