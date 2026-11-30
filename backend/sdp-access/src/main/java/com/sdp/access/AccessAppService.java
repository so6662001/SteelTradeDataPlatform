package com.sdp.access;

import com.sdp.access.AccessSecretVault.Sealed;
import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.persistence.biz.JdbcAccessSecretStore;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntSupplier;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;

/**
 * 企业自己管理应用和密钥（US-D05、US-D06；PG-D02 的“应用管理”）：创建应用、轮换密钥、维护 IP 白名单、停用、重新启用。
 *
 * <p>规则：
 * <ul>
 *   <li>权限点是“应用与密钥、IP 白名单、沙箱、调用日志”（PRD 01 第 3.4 节）：看要查看权限（企业管理员、数据管理员、
 *       接口对接员），改要操作权限（企业管理员、接口对接员）。企业只取登录态里的，别家的应用按“不存在”报 3840；</li>
 *   <li>创建应用要准入已经通过（FL-02，3843），正式环境和沙箱环境都一样〔自行决定〕；</li>
 *   <li>一个环境里一个来源系统只有一个应用（3846），一个环境里最多 {@link #MAX_APPS_PER_ENV} 个应用（3847）〔自行决定〕；</li>
 *   <li>密钥的明文只在创建和轮换的返回值里出现一次（{@link AccessSecretPlain}），库里存的是密文；</li>
 *   <li>状态照 SM-06（{@link AccessAppStateMachine}）：只有启用的应用能轮换；轮换以后新旧密钥并行，
 *       并行期的最后一天结束时旧密钥失效；</li>
 *   <li>每个动作都留痕（密钥操作），密钥只记编号。</li>
 * </ul>
 */
public class AccessAppService {

    public static final int MAX_APPS_PER_ENV = 20;
    public static final int MAX_NAME_LENGTH = 20;
    public static final int MAX_SOURCE_SYSTEM_NAME_LENGTH = 30;

    /** 并行期能选的天数范围，和参数 ingest.keyRotationParallelDays 的范围一样。 */
    public static final int MIN_PARALLEL_DAYS = 1;
    public static final int MAX_PARALLEL_DAYS = 14;

    /** 轮换出来的新密钥有效一年（原型的轮换弹窗没有有效期这一项，到期日是一年以后）。 */
    static final int ROTATED_VALIDITY_YEARS = 1;

    private static final Pattern SOURCE_SYSTEM = Pattern.compile("[A-Z][A-Z0-9-]{1,31}");
    private static final int MAX_APP_KEY_ATTEMPTS = 3;

    private final AccessAppSupport support;
    private final JdbcAccessAppStore apps;
    private final JdbcAccessSecretStore secrets;
    private final AccessSecretVault vault;
    private final AccessKeyGenerator generator;
    private final AccessAdmissionLookup admission;
    private final IdGenerator idGenerator;
    private final IntSupplier defaultParallelDays;

    public AccessAppService(AccessAppSupport support, AccessSecretVault vault, AccessKeyGenerator generator,
            AccessAdmissionLookup admission, IdGenerator idGenerator, IntSupplier defaultParallelDays) {
        this.support = support;
        this.apps = support.apps();
        this.secrets = support.secrets();
        this.vault = vault;
        this.generator = generator;
        this.admission = admission;
        this.idGenerator = idGenerator;
        this.defaultParallelDays = defaultParallelDays;
    }

    /**
     * 创建或者轮换的结果：应用，加上只出现这一次的密钥明文。
     */
    public record Issued(AccessAppView app, AccessSecretPlain secret) {
    }

    /** 登录企业在一个环境里的应用。 */
    public List<AccessAppView> list(AccessEnv env) {
        long enterpriseId = enterpriseOf(Permissions.require(Feature.DN_API_ACCESS, AccessLevel.READ));
        return support.views(apps.list(enterpriseId, env), secrets.active(enterpriseId, env));
    }

    /** 轮换时不选并行期的话用几天（参数中心的“密钥轮换的并行期”）。 */
    public int defaultParallelDays() {
        Permissions.require(Feature.DN_API_ACCESS, AccessLevel.READ);
        return defaultParallelDays.getAsInt();
    }

    /**
     * 创建应用，同时生成第一把密钥。
     *
     * @param validityYears 密钥有效期，一年或两年
     */
    public Issued create(AccessEnv env, String name, String sourceSystem, String sourceSystemName,
            int validityYears) {
        CurrentUser user = Permissions.require(Feature.DN_API_ACCESS, AccessLevel.OPERATE);
        long enterpriseId = enterpriseOf(user);
        String appName = trimmed(name);
        if (appName == null || appName.length() > MAX_NAME_LENGTH) {
            throw new BizException(AccessErrorCode.ACCESS_APP_NAME_INVALID);
        }
        String source = trimmed(sourceSystem);
        String sourceName = trimmed(sourceSystemName);
        if (source == null || !SOURCE_SYSTEM.matcher(source).matches() || sourceName == null
                || sourceName.length() > MAX_SOURCE_SYSTEM_NAME_LENGTH) {
            throw new BizException(AccessErrorCode.ACCESS_SOURCE_SYSTEM_INVALID);
        }
        if (validityYears != 1 && validityYears != 2) {
            throw new BizException(AccessErrorCode.ACCESS_VALIDITY_INVALID);
        }
        if (!admission.admitted(enterpriseId)) {
            throw new BizException(AccessErrorCode.ACCESS_ADMISSION_REQUIRED);
        }
        requireRoom(enterpriseId, env, source);

        LocalDateTime now = support.now();
        long appId = idGenerator.nextId();
        long secretId = idGenerator.nextId();
        AccessSecretPlain plain = generator.newSecret(env);
        AccessSecret secret = new AccessSecret(secretId, appId, 1, AccessSecretStatus.ACTIVE, plain.tail(),
                AccessAppView.endOfDay(now.toLocalDate().plusYears(validityYears)), null, now);
        Sealed sealed = vault.seal(enterpriseId, secretId, secret.seq(), plain);

        AuditEvent event = AuditEvent.of(AuditAction.KEY_CREATE).object(AccessAppSupport.OBJECT_APP, appId)
                .summary("创建应用并生成密钥").build();
        return support.auditLogger().call(event, op -> {
            AccessApp created = null;
            for (int attempt = 0; created == null; attempt++) {
                AccessApp candidate = new AccessApp(appId, enterpriseId, env, generator.newAppKey(env), appName,
                        source, sourceName, AccessAppStateMachine.INITIAL, false, List.of(), null, null, 1, now, now);
                try {
                    created = support.bizTransaction().execute(tx -> {
                        apps.insert(candidate, user.userId());
                        secrets.insert(secret, enterpriseId, env, sealed, user.userId());
                        return support.publish(AccessAppEvent.Type.CREATED, appId, now);
                    });
                } catch (DuplicateKeyException e) {
                    // 要么是别人刚给这个来源系统建了应用，要么是随机的应用标识撞上了已有的（换一个再来）
                    requireRoom(enterpriseId, env, source);
                    if (attempt + 1 >= MAX_APP_KEY_ATTEMPTS) {
                        throw new BizException(AccessErrorCode.ACCESS_APP_STATUS_CONFLICT);
                    }
                }
            }
            op.after(AuditValues.builder().put("应用标识", created.appKey()).put("环境", env)
                    .put("来源系统", source).keyRef("密钥编号", String.valueOf(secretId))
                    .put("有效期到", secret.expiresAt()).build());
            return new Issued(new AccessAppView(created, secret, null), plain);
        });
    }

    /**
     * 轮换密钥（启用 → 轮换中）：生成新密钥，旧密钥在并行期里继续有效。
     *
     * @param parallelDays 并行几天；不选为 null，用参数中心的默认值
     */
    public Issued rotate(long appId, Integer parallelDays) {
        CurrentUser user = Permissions.require(Feature.DN_API_ACCESS, AccessLevel.OPERATE);
        long enterpriseId = enterpriseOf(user);
        AccessApp app = requireOwn(enterpriseId, appId);
        AccessAppStatus to = AccessAppStateMachine.require(app.status(), AccessAppAction.ROTATE);
        int days = parallelDays == null ? defaultParallelDays.getAsInt() : parallelDays;
        if (days < MIN_PARALLEL_DAYS || days > MAX_PARALLEL_DAYS) {
            throw new BizException(AccessErrorCode.ACCESS_PARALLEL_DAYS_INVALID);
        }
        List<AccessSecret> all = secrets.listByApp(appId);
        AccessSecret old = all.stream().filter(secret -> secret.status() == AccessSecretStatus.ACTIVE).findFirst()
                .orElseThrow(() -> new BizException(AccessErrorCode.ACCESS_APP_STATUS_CONFLICT));
        int nextSeq = all.stream().map(AccessSecret::seq).max(Comparator.naturalOrder()).orElse(0) + 1;

        LocalDateTime now = support.now();
        LocalDate today = now.toLocalDate();
        LocalDateTime retireAt = AccessAppView.endOfDay(today.plusDays(days));
        long secretId = idGenerator.nextId();
        AccessSecretPlain plain = generator.newSecret(app.env());
        AccessSecret fresh = new AccessSecret(secretId, appId, nextSeq, AccessSecretStatus.ACTIVE, plain.tail(),
                AccessAppView.endOfDay(today.plusYears(ROTATED_VALIDITY_YEARS)), null, now);
        Sealed sealed = vault.seal(enterpriseId, secretId, nextSeq, plain);

        AuditEvent event = AuditEvent.of(AuditAction.KEY_ROTATE).object(AccessAppSupport.OBJECT_APP, appId)
                .summary("轮换密钥").build();
        return support.auditLogger().call(event, op -> {
            AccessApp after = support.bizTransaction().execute(tx -> {
                if (!apps.changeStatus(app, to, retireAt, null, now)
                        || !secrets.startRetiring(appId, old.secretId(), retireAt, now)) {
                    throw new BizException(AccessErrorCode.ACCESS_APP_STATUS_CONFLICT);
                }
                secrets.insert(fresh, enterpriseId, app.env(), sealed, user.userId());
                return support.publish(AccessAppEvent.Type.ROTATION_STARTED, appId, now);
            });
            op.before(AuditValues.builder().put("状态", app.status())
                    .keyRef("现行的密钥编号", String.valueOf(old.secretId())).build());
            op.after(AuditValues.builder().put("状态", after.status())
                    .keyRef("现行的密钥编号", String.valueOf(secretId))
                    .keyRef("并行期里的密钥编号", String.valueOf(old.secretId()))
                    .put("并行期到", retireAt).put("有效期到", fresh.expiresAt()).build());
            return new Issued(new AccessAppView(after, fresh, null), plain);
        });
    }

    /**
     * 保存 IP 白名单，立即生效。开启时至少一条（3852），最多二十条（3851），写法不对报 3850。
     * 不改状态，任何状态下都能改；关掉白名单时名单留着，下次开启不用重填。
     */
    public AccessAppView updateWhitelist(long appId, boolean enabled, List<String> entries) {
        CurrentUser user = Permissions.require(Feature.DN_API_ACCESS, AccessLevel.OPERATE);
        AccessApp app = requireOwn(enterpriseOf(user), appId);
        IpWhitelist whitelist = IpWhitelist.parse(entries);
        if (enabled && whitelist.isEmpty()) {
            throw new BizException(AccessErrorCode.ACCESS_WHITELIST_EMPTY);
        }
        AuditEvent event = AuditEvent.of(AuditAction.KEY_WHITELIST_CHANGE)
                .object(AccessAppSupport.OBJECT_APP, appId).summary("修改 IP 白名单").build();
        AccessApp after = support.auditLogger().call(event, op -> {
            LocalDateTime now = support.now();
            AccessApp changed = support.bizTransaction().execute(tx -> {
                if (!apps.updateWhitelist(app, enabled, whitelist.entries(), now)) {
                    throw new BizException(AccessErrorCode.ACCESS_APP_STATUS_CONFLICT);
                }
                return support.publish(AccessAppEvent.Type.WHITELIST_CHANGED, appId, now);
            });
            op.before(whitelistValues(app));
            op.after(whitelistValues(changed));
            return changed;
        });
        return support.view(after);
    }

    /** 停用自己的应用。 */
    public AccessAppView disable(long appId) {
        CurrentUser user = Permissions.require(Feature.DN_API_ACCESS, AccessLevel.OPERATE);
        AccessApp app = requireOwn(enterpriseOf(user), appId);
        return support.view(support.disable(app, AccessDisabledBy.ENTERPRISE, null, false));
    }

    /** 重新启用自己停用的应用。平台停用的要平台来启用（3854）。 */
    public AccessAppView enable(long appId) {
        CurrentUser user = Permissions.require(Feature.DN_API_ACCESS, AccessLevel.OPERATE);
        AccessApp app = requireOwn(enterpriseOf(user), appId);
        AccessAppStateMachine.require(app.status(), AccessAppAction.ENABLE);
        if (app.disabledBy() == AccessDisabledBy.OPERATOR) {
            throw new BizException(AccessErrorCode.ACCESS_DISABLED_BY_OPERATOR);
        }
        return support.view(support.enable(app, null, false));
    }

    private AccessApp requireOwn(long enterpriseId, long appId) {
        return apps.findOwn(enterpriseId, appId)
                .orElseThrow(() -> new BizException(AccessErrorCode.ACCESS_APP_NOT_FOUND));
    }

    private void requireRoom(long enterpriseId, AccessEnv env, String sourceSystem) {
        List<AccessApp> existing = apps.list(enterpriseId, env);
        if (existing.stream().anyMatch(app -> app.sourceSystem().equals(sourceSystem))) {
            throw new BizException(AccessErrorCode.ACCESS_SOURCE_SYSTEM_TAKEN);
        }
        if (existing.size() >= MAX_APPS_PER_ENV) {
            throw new BizException(AccessErrorCode.ACCESS_APP_LIMIT_REACHED);
        }
    }

    private static long enterpriseOf(CurrentUser user) {
        if (user.enterpriseId() == null) {
            throw new BizException(AccessErrorCode.ACCESS_APP_NOT_FOUND);
        }
        return user.enterpriseId();
    }

    private static String trimmed(String text) {
        String value = text == null ? "" : text.strip();
        return value.isEmpty() ? null : value;
    }

    private static AuditValues whitelistValues(AccessApp app) {
        // 白名单是企业给自己的应用定的接入配置，不是经营数据，照原样记
        return AuditValues.builder().put("白名单", app.whitelistEnabled() ? "已开启" : "未开启")
                .put("条数", app.whitelist().size()).put("地址和网段", String.join(" ", app.whitelist())).build();
    }
}
