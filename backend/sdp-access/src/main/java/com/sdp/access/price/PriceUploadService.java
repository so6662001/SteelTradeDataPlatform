package com.sdp.access.price;

import com.sdp.access.AccessTime;
import com.sdp.access.price.persistence.biz.JdbcPricePurgeStore;
import com.sdp.access.price.persistence.biz.JdbcPriceUploadStore;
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
import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 企业自己管价格上传（US-D14、US-D15；PG-D05 的价格上传一块；DN-70 至 DN-78）：看现在的设置、开启、关闭、
 * 变更披露用途、改范围、改口径默认值、清除已上传的价格、看变更记录和清除请求。
 *
 * <p>规则：
 * <ul>
 *   <li>权限点是“价格上传开关、范围、清除”（PRD 01 第 3.4 节）：只有企业管理员有，看要查看权限，改要操作权限。
 *       企业只取登录态里的；</li>
 *   <li>只经营非钢材的企业没有这一项（SM-11）：能看（看到的是“不适用”），改的都报 3979；</li>
 *   <li>状态照 SM-11（{@link PriceUploadStateMachine}），默认关闭。开启要确认《价格数据授权条款》（3972）；
 *       “仅自查与对标”没有开放时选它报 3973；</li>
 *   <li>范围、口径默认值只有开启以后才能改（3974）；关闭以后留着，再开启时不给新的就带出原来的；
 *       和现在一样的不保存（3976）；</li>
 *   <li>改设置是带版本号和原状态条件的更新，没改成报 3971；</li>
 *   <li>每次变更在一个事务里：改设置、记一行变更记录、留痕（规则变更类的“上传设置变更”）；
 *       开关、范围、用途的变更还通知企业管理员（DN-78；通知事件只认这三项，改口径、清除不发）；</li>
 *   <li>清除：登记一个请求、记变更记录、留痕在一个事务里，提交以后把消息交给数据处理服务；交不出去不算失败，
 *       请求留着等补发。清除只清价格和金额及其口径，销量保留，已披露的历史价格聚合不回溯（PV-58）；
 *       这里不执行清除，也不返回清了多少行；</li>
 *   <li>关闭时可以选同时清除（US-D15 第 2 条）：一次留痕、一行变更记录（开关）、一个清除请求（全部）。</li>
 * </ul>
 * 设置里没有任何价格数据；留痕里只有状态、范围的编码和口径。
 */
public class PriceUploadService {

    /** 审计里的对象类型：设置的对象标识是企业标识，清除请求的是请求标识。 */
    public static final String OBJECT_SETTING = "PRICE_UPLOAD_SETTING";
    public static final String OBJECT_PURGE = "PRICE_PURGE_REQUEST";

    public static final int MAX_PAGE_SIZE = 100;

    private static final int MAX_NAME_LENGTH = 64;
    private static final int MAX_AUDIT_VALUES = 10;

    private final JdbcPriceUploadStore settings;
    private final JdbcPricePurgeStore purges;
    private final PriceUploadEligibility eligibility;
    private final PriceScopeCatalog catalog;
    private final PricePurgeDispatcher dispatcher;
    private final NotificationPublisher notifications;
    private final TransactionOperations bizTransaction;
    private final AuditLogger auditLogger;
    private final IdGenerator idGenerator;
    private final Clock clock;
    private final boolean selfUsageAvailable;

    /**
     * @param selfUsageAvailable “仅用于本企业自查与行业对标”这个用途开放了没有。DN-73 是 P1，N-06 待确认，正式运行给 false
     */
    public PriceUploadService(JdbcPriceUploadStore settings, JdbcPricePurgeStore purges,
            PriceUploadEligibility eligibility, PriceScopeCatalog catalog, PricePurgeDispatcher dispatcher,
            NotificationPublisher notifications, TransactionOperations bizTransaction, AuditLogger auditLogger,
            IdGenerator idGenerator, Clock clock, boolean selfUsageAvailable) {
        this.settings = settings;
        this.purges = purges;
        this.eligibility = eligibility;
        this.catalog = catalog;
        this.dispatcher = dispatcher;
        this.notifications = notifications;
        this.bizTransaction = bizTransaction;
        this.auditLogger = auditLogger;
        this.idGenerator = idGenerator;
        this.clock = clock;
        this.selfUsageAvailable = selfUsageAvailable;
    }

    /**
     * 页面上看到的设置。
     *
     * @param applicable         这家企业有没有价格上传这一项（只经营非钢材的没有）
     * @param selfUsageAvailable “仅自查与对标”能不能选
     * @param canOperate         现在登录的人能不能改
     */
    public record View(PriceUploadSetting setting, boolean applicable, boolean selfUsageAvailable,
                       boolean canOperate) {
    }

    /**
     * 提交清除的结果。
     *
     * @param dispatched 消息交给数据处理服务了没有；没有交出去的留着等补发
     */
    public record PurgeResult(PricePurgeRequest request, boolean dispatched) {
    }

    /**
     * 关闭的结果。
     *
     * @param purge 关闭时选了同时清除才有，否则为 null
     */
    public record CloseResult(View view, PurgeResult purge) {
    }

    /** 登录企业现在的价格上传设置。 */
    public View view() {
        long enterpriseId = enterpriseOf(Permissions.require(Feature.DN_PRICE_UPLOAD, AccessLevel.READ));
        return viewOf(current(enterpriseId));
    }

    /**
     * 开启（SM-11：关闭 → 开启）。
     *
     * @param termsConfirmed 确认了《价格数据授权条款》没有
     * @param usage          披露用途：{@link PriceUploadStatus#ON_SHARE} 或 {@link PriceUploadStatus#ON_SELF}
     * @param scope          上传范围；不给（null）就用上次留下的，从来没有设过是不限
     * @param defaults       口径默认值；不给（null）就用上次留下的，从来没有设过是含税、仓库自提价、理计
     */
    public View open(boolean termsConfirmed, PriceUploadStatus usage, PriceScope scope, PriceDefaults defaults) {
        CurrentUser user = Permissions.require(Feature.DN_PRICE_UPLOAD, AccessLevel.OPERATE);
        long enterpriseId = applicableEnterpriseOf(user);
        requireUsage(usage);
        if (!termsConfirmed) {
            throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_TERMS_NOT_CONFIRMED);
        }
        PriceUploadSetting before = current(enterpriseId);
        PriceUploadStatus to = PriceUploadStateMachine.require(before.status(), PriceUploadStateMachine.openAs(usage));
        PriceScope newScope = scope == null ? before.scope() : checked(scope);
        PriceDefaults newDefaults = defaults == null ? before.defaults() : defaults;
        LocalDateTime now = AccessTime.now(clock);
        PriceUploadSetting after = new PriceUploadSetting(enterpriseId, to, newScope, newDefaults, now, now,
                user.userId(), nameOf(user), null, before.version() + 1,
                before.stored() ? before.createdAt() : now, now);
        String summary = "开启价格上传（" + usageLabel(to) + "）";
        apply(user, before, after, PriceUploadChange.Type.SWITCH, summary, null, now, null);
        return viewOf(after);
    }

    /**
     * 关闭（SM-11：开启 → 关闭）。关闭以后接口收到的价格字段一律丢弃；已上传的价格留着，除非同时清除。
     *
     * @param purgeUploaded 是不是同时清除已上传的价格与金额（全部）
     */
    public CloseResult close(boolean purgeUploaded) {
        CurrentUser user = Permissions.require(Feature.DN_PRICE_UPLOAD, AccessLevel.OPERATE);
        long enterpriseId = applicableEnterpriseOf(user);
        PriceUploadSetting before = current(enterpriseId);
        PriceUploadStatus to = PriceUploadStateMachine.require(before.status(), PriceUploadAction.CLOSE);
        LocalDateTime now = AccessTime.now(clock);
        PriceUploadSetting after = new PriceUploadSetting(enterpriseId, to, before.scope(), before.defaults(),
                before.termsConfirmedAt(), before.openedAt(), before.openedBy(), before.openedByName(), now,
                before.version() + 1, before.createdAt(), now);
        PricePurgeRequest request = purgeUploaded ? newRequest(user, enterpriseId, PricePurgeRequest.Range.ALL, null,
                now) : null;
        String summary = purgeUploaded ? "关闭价格上传，并清除已上传的价格与金额（全部）" : "关闭价格上传";
        apply(user, before, after, PriceUploadChange.Type.SWITCH, summary, null, now, request);
        return new CloseResult(viewOf(after), request == null ? null : dispatched(request));
    }

    /** 变更披露用途（SM-11：两种开启之间）。没有开启、或者用途没有变，报 3970。 */
    public View changeUsage(PriceUploadStatus usage) {
        CurrentUser user = Permissions.require(Feature.DN_PRICE_UPLOAD, AccessLevel.OPERATE);
        long enterpriseId = applicableEnterpriseOf(user);
        requireUsage(usage);
        PriceUploadSetting before = current(enterpriseId);
        PriceUploadStatus to = PriceUploadStateMachine.require(before.status(),
                PriceUploadStateMachine.usageTo(usage));
        LocalDateTime now = AccessTime.now(clock);
        PriceUploadSetting after = new PriceUploadSetting(enterpriseId, to, before.scope(), before.defaults(),
                before.termsConfirmedAt(), before.openedAt(), before.openedBy(), before.openedByName(),
                before.closedAt(), before.version() + 1, before.createdAt(), now);
        apply(user, before, after, PriceUploadChange.Type.USAGE, "披露用途改为“" + usageLabel(to) + "”", null, now,
                null);
        return viewOf(after);
    }

    /** 改上传范围（DN-71）。只有开启着才能改。范围以外的价格字段从这以后丢弃，已经收下的不动。 */
    public View changeScope(PriceScope scope) {
        CurrentUser user = Permissions.require(Feature.DN_PRICE_UPLOAD, AccessLevel.OPERATE);
        long enterpriseId = applicableEnterpriseOf(user);
        if (scope == null) {
            throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
        }
        PriceUploadSetting before = enabledSetting(enterpriseId);
        PriceScope newScope = checked(scope);
        if (newScope.equals(before.scope())) {
            throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_SAME_AS_CURRENT);
        }
        LocalDateTime now = AccessTime.now(clock);
        PriceUploadSetting after = new PriceUploadSetting(enterpriseId, before.status(), newScope, before.defaults(),
                before.termsConfirmedAt(), before.openedAt(), before.openedBy(), before.openedByName(),
                before.closedAt(), before.version() + 1, before.createdAt(), now);
        apply(user, before, after, PriceUploadChange.Type.SCOPE, "上传范围改为：" + scopeText(newScope),
                PriceUploadChange.detailOf(newScope), now, null);
        return viewOf(after);
    }

    /** 改口径默认值（DN-76）。只有开启着才能改。 */
    public View changeDefaults(PriceDefaults defaults) {
        CurrentUser user = Permissions.require(Feature.DN_PRICE_UPLOAD, AccessLevel.OPERATE);
        long enterpriseId = applicableEnterpriseOf(user);
        if (defaults == null) {
            throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
        }
        PriceUploadSetting before = enabledSetting(enterpriseId);
        if (defaults.equals(before.defaults())) {
            throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_SAME_AS_CURRENT);
        }
        LocalDateTime now = AccessTime.now(clock);
        PriceUploadSetting after = new PriceUploadSetting(enterpriseId, before.status(), before.scope(), defaults,
                before.termsConfirmedAt(), before.openedAt(), before.openedBy(), before.openedByName(),
                before.closedAt(), before.version() + 1, before.createdAt(), now);
        apply(user, before, after, PriceUploadChange.Type.DEFAULTS, "口径默认值改为：" + defaultsText(defaults),
                PriceUploadChange.detailOf(defaults), now, null);
        return viewOf(after);
    }

    /**
     * 清除已上传的价格与金额（US-D15 第 2 条；SM-11：什么状态下都可以）。不改变开关的状态。
     *
     * @param range      清除范围
     * @param beforeDate 范围是“指定业务日期之前”时给：清业务日期早于这一天的，不能晚于今天；范围是“全部”时不给
     */
    public PurgeResult submitPurge(PricePurgeRequest.Range range, LocalDate beforeDate) {
        CurrentUser user = Permissions.require(Feature.DN_PRICE_UPLOAD, AccessLevel.OPERATE);
        long enterpriseId = applicableEnterpriseOf(user);
        if (range == null) {
            throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
        }
        LocalDateTime now = AccessTime.now(clock);
        boolean dated = range == PricePurgeRequest.Range.BEFORE_DATE;
        if (dated != (beforeDate != null) || (dated && beforeDate.isAfter(now.toLocalDate()))) {
            throw new BizException(PriceUploadErrorCode.PRICE_PURGE_RANGE_INVALID);
        }
        PriceUploadSetting setting = current(enterpriseId);
        PriceUploadStateMachine.require(setting.status(), PriceUploadAction.PURGE);
        PricePurgeRequest request = newRequest(user, enterpriseId, range, beforeDate, now);
        String summary = "清除已上传的价格与金额（" + rangeText(request) + "）";
        PriceUploadChange change = new PriceUploadChange(idGenerator.nextId(), enterpriseId,
                PriceUploadChange.Type.PURGE, summary, null, user.userId(), nameOf(user), now);
        AuditEvent event = AuditEvent.of(AuditAction.UPLOAD_SETTING_CHANGE).object(OBJECT_PURGE, request.requestId())
                .summary(summary).build();
        auditLogger.call(event, op -> {
            bizTransaction.executeWithoutResult(tx -> {
                purges.insert(request);
                settings.insertChange(change);
            });
            op.after(AuditValues.builder().put("状态", setting.status().label()).put("清除范围", rangeText(request))
                    .build());
            return request;
        });
        return dispatched(request);
    }

    /**
     * 登录企业的变更记录，新的在前。
     *
     * @param cursor 上一页给的游标；第一页为 null
     */
    public KeysetPage<PriceUploadChange> changes(String cursor, int pageSize) {
        long enterpriseId = enterpriseOf(Permissions.require(Feature.DN_PRICE_UPLOAD, AccessLevel.READ));
        Long after = afterOf(cursor, pageSize);
        List<PriceUploadChange> rows = settings.changes(enterpriseId, after,
                JdbcPriceUploadStore.CHANGE_ORDER.fetchSize(pageSize));
        return JdbcPriceUploadStore.CHANGE_ORDER.page(rows, pageSize, row -> List.of(row.changeId()));
    }

    /** 登录企业提交过的清除请求，新的在前。 */
    public KeysetPage<PricePurgeRequest> purgeRequests(String cursor, int pageSize) {
        long enterpriseId = enterpriseOf(Permissions.require(Feature.DN_PRICE_UPLOAD, AccessLevel.READ));
        Long after = afterOf(cursor, pageSize);
        List<PricePurgeRequest> rows = purges.page(enterpriseId, after, JdbcPricePurgeStore.ORDER.fetchSize(pageSize));
        return JdbcPricePurgeStore.ORDER.page(rows, pageSize, row -> List.of(row.requestId()));
    }

    /**
     * 一次设置变更：改设置、记变更记录、（关闭时同时清除的）登记清除请求、发通知在一个事务里，外面套留痕。
     */
    private void apply(CurrentUser user, PriceUploadSetting before, PriceUploadSetting after,
            PriceUploadChange.Type type, String summary, String detail, LocalDateTime now, PricePurgeRequest purge) {
        long enterpriseId = after.enterpriseId();
        PriceUploadChange change = new PriceUploadChange(idGenerator.nextId(), enterpriseId, type, summary, detail,
                user.userId(), nameOf(user), now);
        AuditEvent event = AuditEvent.of(AuditAction.UPLOAD_SETTING_CHANGE).object(OBJECT_SETTING, enterpriseId)
                .summary(summary).build();
        auditLogger.call(event, op -> {
            try {
                bizTransaction.executeWithoutResult(tx -> {
                    if (before.stored()) {
                        if (!settings.update(after, before.version(), before.status())) {
                            throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_CONFLICT);
                        }
                    } else {
                        settings.insert(after);
                    }
                    settings.insertChange(change);
                    if (purge != null) {
                        purges.insert(purge);
                    }
                    if (notified(type)) {
                        notifications.publish(NotificationRequest.of(NotifyEvent.DN_PRICE_SETTING_CHANGED)
                                .enterprise(enterpriseId).dedupKey("price-upload-" + change.changeId())
                                .variable("item", type.label()).build());
                    }
                });
            } catch (DuplicateKeyException e) {
                // 第一次开启时别人抢先插入了这家企业的行
                throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_CONFLICT);
            }
            op.before(settingValues(before));
            op.after(settingValues(after));
            return after;
        });
    }

    /** DN-78 和通知事件的定义：开关、范围、用途的变更通知企业管理员。 */
    private static boolean notified(PriceUploadChange.Type type) {
        return type == PriceUploadChange.Type.SWITCH || type == PriceUploadChange.Type.SCOPE
                || type == PriceUploadChange.Type.USAGE;
    }

    private PurgeResult dispatched(PricePurgeRequest request) {
        boolean sent = dispatcher.dispatch(request);
        return new PurgeResult(purges.find(request.requestId()).orElse(request), sent);
    }

    private PricePurgeRequest newRequest(CurrentUser user, long enterpriseId, PricePurgeRequest.Range range,
            LocalDate beforeDate, LocalDateTime now) {
        return new PricePurgeRequest(idGenerator.nextId(), enterpriseId, range, beforeDate,
                PricePurgeRequest.Status.REQUESTED, user.userId(), nameOf(user), now, null, null);
    }

    private PriceUploadSetting current(long enterpriseId) {
        return settings.find(enterpriseId).orElseGet(() -> PriceUploadSetting.initial(enterpriseId));
    }

    private PriceUploadSetting enabledSetting(long enterpriseId) {
        PriceUploadSetting setting = current(enterpriseId);
        if (!setting.status().enabled()) {
            throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_NOT_ENABLED);
        }
        return setting;
    }

    private View viewOf(PriceUploadSetting setting) {
        return new View(setting, eligibility.applicable(setting.enterpriseId()), selfUsageAvailable,
                Permissions.has(Feature.DN_PRICE_UPLOAD, AccessLevel.OPERATE));
    }

    private void requireUsage(PriceUploadStatus usage) {
        if (usage == null || !usage.enabled()) {
            throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
        }
        if (usage == PriceUploadStatus.ON_SELF && !selfUsageAvailable) {
            throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_USAGE_NOT_AVAILABLE);
        }
    }

    /** 范围收拾规整，再核对大类、品牌在主数据里有没有。 */
    private PriceScope checked(PriceScope scope) {
        PriceScope normalized = PriceScope.normalized(scope.categories(), scope.products(), scope.mills(),
                scope.warehouses());
        Set<String> unknownCategories = normalized.categories().isEmpty() ? Set.of()
                : catalog.unknown(PriceScopeCatalog.Dimension.CATEGORY, normalized.categories());
        Set<String> unknownMills = normalized.mills().isEmpty() ? Set.of()
                : catalog.unknown(PriceScopeCatalog.Dimension.MILL, normalized.mills());
        if (!unknownCategories.isEmpty() || !unknownMills.isEmpty()) {
            throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_SCOPE_INVALID);
        }
        return normalized;
    }

    private long applicableEnterpriseOf(CurrentUser user) {
        long enterpriseId = enterpriseOf(user);
        if (!eligibility.applicable(enterpriseId)) {
            throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_NOT_APPLICABLE);
        }
        return enterpriseId;
    }

    private static Long afterOf(String cursor, int pageSize) {
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
        }
        return cursor == null || cursor.isBlank() ? null : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
    }

    private static String usageLabel(PriceUploadStatus status) {
        return status == PriceUploadStatus.ON_SELF ? "仅用于本企业自查与行业对标" : "参与对上游的聚合披露";
    }

    private static String rangeText(PricePurgeRequest request) {
        return request.range() == PricePurgeRequest.Range.ALL ? "全部"
                : "业务日期早于 " + request.beforeDate() + " 的";
    }

    private static String scopeText(PriceScope scope) {
        if (scope.unrestricted()) {
            return "不限";
        }
        return "大类 " + countText(scope.categories()) + "、品名 " + countText(scope.products()) + "、品牌 "
                + countText(scope.mills()) + "、仓库 " + countText(scope.warehouses());
    }

    private static String countText(List<String> values) {
        return values.isEmpty() ? "不限" : values.size() + " 个";
    }

    private static String defaultsText(PriceDefaults defaults) {
        return (defaults.taxIncluded() ? "含税" : "不含税") + "、" + defaults.term().label() + "、"
                + defaults.weightMode().wire();
    }

    /** 留痕里的设置：状态、范围的编码、口径。名字里不带“价”字（审计组件会把名字像价格的值屏蔽掉）。 */
    static AuditValues settingValues(PriceUploadSetting setting) {
        return AuditValues.builder().put("状态", setting.status().label())
                .put("范围·大类", listText(setting.scope().categories()))
                .put("范围·品名", listText(setting.scope().products()))
                .put("范围·品牌", listText(setting.scope().mills()))
                .put("范围·仓库", listText(setting.scope().warehouses()))
                .put("口径", defaultsText(setting.defaults())).build();
    }

    private static String listText(List<String> values) {
        if (values.isEmpty()) {
            return "不限";
        }
        String head = String.join("、", values.subList(0, Math.min(values.size(), MAX_AUDIT_VALUES)));
        return values.size() <= MAX_AUDIT_VALUES ? head : head + " 等 " + values.size() + " 个";
    }

    private static long enterpriseOf(CurrentUser user) {
        if (user.enterpriseId() == null) {
            throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
        }
        return user.enterpriseId();
    }

    /** 记下来的姓名：账号上没有登记姓名时为 null；太长的截到列宽。 */
    private static String nameOf(CurrentUser user) {
        String name = user.userName() == null ? null : user.userName().strip();
        if (name == null || name.isEmpty()) {
            return null;
        }
        return name.length() <= MAX_NAME_LENGTH ? name : name.substring(0, MAX_NAME_LENGTH);
    }
}
