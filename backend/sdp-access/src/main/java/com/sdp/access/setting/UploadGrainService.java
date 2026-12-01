package com.sdp.access.setting;

import com.sdp.access.AccessApp;
import com.sdp.access.AccessEnv;
import com.sdp.access.AccessTime;
import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.setting.persistence.biz.JdbcUploadGrainSwitchStore;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 企业自己设置上传粒度（US-D08；PG-D05 的“上传粒度”）：看各来源系统现在的粒度、提交切换、撤销待生效的切换、看切换记录。
 *
 * <p>规则：
 * <ul>
 *   <li>权限点是“上传粒度”（PRD 01 第 3.4 节）：看要查看权限（企业管理员、数据管理员、接口对接员），提交和撤销要操作权限
 *       （只有企业管理员）。企业只取登录态里的，别家的来源系统、别家的切换按“没有”报 3940、3941；</li>
 *   <li>按“企业 + 来源系统”设置，正式环境和沙箱环境各设各的：来源系统就是这个环境里某个应用登记的来源系统
 *       （一个环境里一个来源系统一个应用），应用停用了也照样能设〔自行决定〕；没有切换过的来源系统是行级；</li>
 *   <li>状态照 SM-10（{@link UploadGrainSwitchStateMachine}）；生效业务日期不早于明天（DN-84，3944）；
 *       目标粒度要和生效业务日期那天本来用的不一样（3945）；一个来源系统同时只有一条待生效的（3946）；</li>
 *   <li>频率上限（N-09）：同一个来源系统在提交时间所在的自然月里提交的次数不超过平台参数“粒度切换频率”，
 *       撤销了的也算（原型“撤销不恢复本月的切换次数”），超了报 3947；</li>
 *   <li>撤销只能在生效业务日期到来以前（3948）；改状态都是带条件的更新，没改成报 3943；</li>
 *   <li>提交、撤销都留痕（规则变更类的“上传设置变更”）。提交和撤销不发通知：PRD 08 第 8 节只有“粒度切换已生效”一条，
 *       由 {@link UploadGrainActivator} 在到生效业务日期时发。</li>
 * </ul>
 */
public class UploadGrainService {

    /** 审计里的对象类型。对象标识是切换的内部标识。 */
    public static final String OBJECT_SWITCH = "UPLOAD_GRAIN_SWITCH";

    public static final int MAX_PAGE_SIZE = 100;

    private static final int MAX_NAME_LENGTH = 64;

    private final JdbcUploadGrainSwitchStore switches;
    private final JdbcAccessAppStore apps;
    private final TransactionOperations bizTransaction;
    private final AuditLogger auditLogger;
    private final IdGenerator idGenerator;
    private final IntSupplier maxSwitchesPerMonth;
    private final Clock clock;

    public UploadGrainService(JdbcUploadGrainSwitchStore switches, JdbcAccessAppStore apps,
            TransactionOperations bizTransaction, AuditLogger auditLogger, IdGenerator idGenerator,
            IntSupplier maxSwitchesPerMonth, Clock clock) {
        this.switches = switches;
        this.apps = apps;
        this.bizTransaction = bizTransaction;
        this.auditLogger = auditLogger;
        this.idGenerator = idGenerator;
        this.maxSwitchesPerMonth = maxSwitchesPerMonth;
        this.clock = clock;
    }

    /**
     * 一个来源系统现在的粒度。
     *
     * @param grainEffectiveFrom 现在的粒度从哪个业务日期起用的；没有切换过的是登记来源系统（创建应用）的那一天
     * @param pendingSwitch      还没有到生效业务日期的那条待生效的切换；没有为 null
     * @param switchesThisMonth  本月已经提交过几次（撤销了的也算）
     * @param canSwitch          现在能不能提交切换
     */
    public record SourceGrain(String sourceSystem, String sourceSystemName, UploadGrain grain,
                              LocalDate grainEffectiveFrom, UploadGrainSwitch pendingSwitch, int switchesThisMonth,
                              boolean canSwitch) {
    }

    /**
     * 一个环境里各来源系统的粒度。
     *
     * @param today                 今天（东八区）
     * @param earliestEffectiveDate 现在提交切换，生效业务日期最早能选哪一天
     * @param maxSwitchesPerMonth   同一个来源系统每个自然月最多提交几次
     */
    public record Overview(AccessEnv env, LocalDate today, LocalDate earliestEffectiveDate, int maxSwitchesPerMonth,
                           List<SourceGrain> sources) {
    }

    /** 登录企业在一个环境里各来源系统的粒度，按来源系统编码排。 */
    public Overview overview(AccessEnv env) {
        long enterpriseId = enterpriseOf(Permissions.require(Feature.DN_UPLOAD_GRAIN, AccessLevel.READ));
        if (env == null) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        }
        LocalDate today = today();
        int max = maxSwitchesPerMonth.getAsInt();
        List<UploadGrainSwitch> live = switches.liveOfEnv(enterpriseId, env);
        Map<String, Integer> submitted = switches.countSubmittedBySource(enterpriseId, env, monthStart(today),
                monthStart(today).plusMonths(1));
        List<SourceGrain> sources = new ArrayList<>();
        for (AccessApp app : apps.list(enterpriseId, env)) {
            UploadGrainTimeline timeline = new UploadGrainTimeline(
                    live.stream().filter(each -> each.sourceSystem().equals(app.sourceSystem())).toList());
            int used = submitted.getOrDefault(app.sourceSystem(), 0);
            LocalDate from = timeline.inEffectAt(today).map(UploadGrainSwitch::effectiveDate)
                    .orElse(app.createdAt().toLocalDate());
            UploadGrainSwitch upcoming = timeline.pending().filter(each -> each.cancellable(today)).orElse(null);
            sources.add(new SourceGrain(app.sourceSystem(), app.sourceSystemName(), timeline.grainAt(today), from,
                    upcoming, used, timeline.pending().isEmpty() && used < max));
        }
        return new Overview(env, today, today.plusDays(1), max, sources);
    }

    /**
     * 提交一次粒度切换（SM-10：提交以后是待生效）。
     *
     * @param effectiveDate 生效业务日期，不早于明天
     */
    public UploadGrainSwitch submit(AccessEnv env, String sourceSystem, UploadGrain toGrain,
            LocalDate effectiveDate) {
        CurrentUser user = Permissions.require(Feature.DN_UPLOAD_GRAIN, AccessLevel.OPERATE);
        long enterpriseId = enterpriseOf(user);
        String source = trimmed(sourceSystem);
        if (env == null || source == null || toGrain == null || effectiveDate == null) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        }
        requireSource(enterpriseId, env, source);
        UploadGrainSwitchStatus status = UploadGrainSwitchStateMachine.require(null, UploadGrainSwitchAction.SUBMIT);
        LocalDateTime now = AccessTime.now(clock);
        LocalDate today = now.toLocalDate();
        if (!effectiveDate.isAfter(today)) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_GRAIN_EFFECTIVE_DATE_TOO_EARLY);
        }
        UploadGrainTimeline timeline = new UploadGrainTimeline(switches.liveOfSource(enterpriseId, env, source));
        if (timeline.pending().isPresent()) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_GRAIN_PENDING_EXISTS);
        }
        UploadGrain fromGrain = timeline.grainAt(effectiveDate);
        if (fromGrain == toGrain) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_GRAIN_SAME_AS_CURRENT);
        }
        int max = maxSwitchesPerMonth.getAsInt();
        LocalDateTime monthFrom = monthStart(today);
        LocalDateTime monthTo = monthFrom.plusMonths(1);
        if (switches.countSubmitted(enterpriseId, env, source, monthFrom, monthTo) >= max) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_LIMIT_REACHED);
        }
        UploadGrainSwitch pending = new UploadGrainSwitch(idGenerator.nextId(), enterpriseId, env, source, fromGrain,
                toGrain, effectiveDate, status, user.userId(), nameOf(user), now, null, null, null, null, now);

        AuditEvent event = AuditEvent.of(AuditAction.UPLOAD_SETTING_CHANGE).object(OBJECT_SWITCH, pending.switchId())
                .summary("提交上传粒度切换").build();
        return auditLogger.call(event, op -> {
            try {
                bizTransaction.executeWithoutResult(tx -> {
                    switches.insertPending(pending);
                    // 插入以后再数一遍：两次提交中间夹着一次撤销时，前面那次检查看到的次数已经不是现在的了
                    if (switches.countSubmitted(enterpriseId, env, source, monthFrom, monthTo) > max) {
                        throw new BizException(UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_LIMIT_REACHED);
                    }
                });
            } catch (DuplicateKeyException e) {
                // 别人刚给这个来源系统提交了一条待生效的
                throw new BizException(UploadSettingErrorCode.UPLOAD_GRAIN_PENDING_EXISTS);
            }
            op.before(AuditValues.builder().put("环境", env).put("来源系统", source).put("粒度", fromGrain).build());
            op.after(switchValues(pending));
            return pending;
        });
    }

    /** 撤销一条待生效的切换（SM-10：待生效 → 已取消）。只能在生效业务日期到来以前。 */
    public UploadGrainSwitch cancel(long switchId) {
        CurrentUser user = Permissions.require(Feature.DN_UPLOAD_GRAIN, AccessLevel.OPERATE);
        long enterpriseId = enterpriseOf(user);
        UploadGrainSwitch current = switches.findOwn(enterpriseId, switchId)
                .orElseThrow(() -> new BizException(UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_NOT_FOUND));
        UploadGrainSwitchStateMachine.require(current.status(), UploadGrainSwitchAction.CANCEL);
        if (!current.cancellable(today())) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_GRAIN_CANCEL_TOO_LATE);
        }
        AuditEvent event = AuditEvent.of(AuditAction.UPLOAD_SETTING_CHANGE).object(OBJECT_SWITCH, switchId)
                .summary("撤销待生效的上传粒度切换").build();
        return auditLogger.call(event, op -> {
            LocalDateTime now = AccessTime.now(clock);
            UploadGrainSwitch after = bizTransaction.execute(tx -> {
                if (!switches.cancel(enterpriseId, switchId, now.toLocalDate(), user.userId(), nameOf(user), now)) {
                    throw new BizException(UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_CONFLICT);
                }
                return switches.find(switchId)
                        .orElseThrow(() -> new BizException(UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_NOT_FOUND));
            });
            op.before(switchValues(current));
            op.after(switchValues(after));
            return after;
        });
    }

    /**
     * 登录企业在一个环境里的切换记录，新提交的在前，键集翻页。
     *
     * @param sourceSystem 只看这个来源系统的；不限为 null
     * @param cursor       上一页给的游标；第一页为 null
     */
    public KeysetPage<UploadGrainSwitch> page(AccessEnv env, String sourceSystem, String cursor, int pageSize) {
        long enterpriseId = enterpriseOf(Permissions.require(Feature.DN_UPLOAD_GRAIN, AccessLevel.READ));
        if (env == null || pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        }
        Long after = cursor == null || cursor.isBlank() ? null
                : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
        List<UploadGrainSwitch> rows = switches.page(enterpriseId, env, trimmed(sourceSystem), after,
                JdbcUploadGrainSwitchStore.ORDER.fetchSize(pageSize));
        return JdbcUploadGrainSwitchStore.ORDER.page(rows, pageSize, row -> List.of(row.switchId()));
    }

    /** 今天（东八区）。给页面算“还能不能撤销”用。 */
    public LocalDate today() {
        return AccessTime.now(clock).toLocalDate();
    }

    private void requireSource(long enterpriseId, AccessEnv env, String sourceSystem) {
        boolean exists = apps.list(enterpriseId, env).stream()
                .anyMatch(app -> app.sourceSystem().equals(sourceSystem));
        if (!exists) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_SETTING_SOURCE_NOT_FOUND);
        }
    }

    static AuditValues switchValues(UploadGrainSwitch each) {
        return AuditValues.builder().put("环境", each.env()).put("来源系统", each.sourceSystem())
                .put("原粒度", each.fromGrain()).put("新粒度", each.toGrain())
                .put("生效业务日期", each.effectiveDate()).put("状态", each.status()).build();
    }

    private static LocalDateTime monthStart(LocalDate day) {
        return day.withDayOfMonth(1).atStartOfDay();
    }

    private static long enterpriseOf(CurrentUser user) {
        if (user.enterpriseId() == null) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        }
        return user.enterpriseId();
    }

    /** 记在切换上的姓名：账号上没有登记姓名时为 null；太长的截到列宽。 */
    private static String nameOf(CurrentUser user) {
        String name = trimmed(user.userName());
        return name == null || name.length() <= MAX_NAME_LENGTH ? name : name.substring(0, MAX_NAME_LENGTH);
    }

    private static String trimmed(String text) {
        if (text == null) {
            return null;
        }
        String stripped = text.strip();
        return stripped.isEmpty() ? null : stripped;
    }
}
