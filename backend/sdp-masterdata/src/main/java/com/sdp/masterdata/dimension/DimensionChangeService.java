package com.sdp.masterdata.dimension;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.error.BizException;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.id.IdGenerator;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.ProductInfo;
import com.sdp.masterdata.category.CategoryErrorCode;
import com.sdp.masterdata.category.DimensionTemplate;
import com.sdp.masterdata.category.Product;
import com.sdp.masterdata.dimension.DimensionChange.AddAlias;
import com.sdp.masterdata.dimension.DimensionChange.AddDnEntry;
import com.sdp.masterdata.dimension.DimensionChange.AddStdValue;
import com.sdp.masterdata.dimension.DimensionChange.AdjustTolerance;
import com.sdp.masterdata.dimension.DimensionChange.DissolveMergeGroup;
import com.sdp.masterdata.dimension.DimensionChange.DropCandidate;
import com.sdp.masterdata.dimension.DimensionChange.PublishBandScheme;
import com.sdp.masterdata.dimension.DimensionChange.RegisterCandidate;
import com.sdp.masterdata.dimension.DimensionChange.RemoveAlias;
import com.sdp.masterdata.dimension.DimensionChange.RemoveDnEntry;
import com.sdp.masterdata.dimension.DimensionChange.SaveMergeGroup;
import com.sdp.masterdata.dimension.DimensionChange.SaveTheoryWeight;
import com.sdp.masterdata.dimension.DimensionChange.SetStdValueStatus;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry.ChangeType;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry.HistoryHandling;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry.ObjectType;
import com.sdp.masterdata.dimension.DimensionRules.ValueDraft;
import com.sdp.masterdata.dimension.persistence.biz.JdbcDimensionChangeLogStore;
import com.sdp.masterdata.dimension.persistence.biz.JdbcDimensionStore;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 统计维度、分段与取值表的改动：校验和生效（US-O12、PG-O07）。
 *
 * <p><b>这里没有、也不要加“直接改直接生效”的页面接口。</b>PG-O07 规定全部对象的编辑流程统一为
 * “保存草稿 → 影响评估 → 填写原因和生效日期后提交 → 另一人复核 → 到生效日期生效”（MD-29，状态机 SM-25），
 * 那是主数据变更流程（T-M1-05）的事。这个类只给变更流程两个模块内的入口：
 * <ul>
 *   <li>{@link #check}：按现在的数据把规则走一遍，不改任何东西。保存草稿、提交、复核通过时都可以调；</li>
 *   <li>{@link #apply}：到生效日期时调。重新把规则走一遍（提交以后数据可能变了），然后在一个业务库事务里改数据、
 *       写变更日志；事务外面包着审计（先留痕，再动手）；提交以后发领域事件。</li>
 * </ul>
 * 谁能提交、谁能复核、什么时候生效、取值入表的企业数门槛（PV-109，统计来自上传）、影响评估、回补批次怎么排，
 * 都由变更流程管，不在这里。每次生效在变更日志里留一行，返回它的标识：归一回补批次用这个标识引用这次变更。
 *
 * <p>同时进行的两个变更：带版本号的行带着读出来时的版本号改，后到的那个改不到行，报“数据已经被别的变更改过”；
 * 写法、版本号的重复由唯一键兜底。规则见 {@link DimensionRules}。
 */
public class DimensionChangeService {

    static final String AUDIT_VALUE = "DIM_STD_VALUE";
    static final String AUDIT_ALIAS = "DIM_STD_ALIAS";
    static final String AUDIT_DN = "DIM_DN_MAP";
    static final String AUDIT_GROUP = "DIM_MERGE_GROUP";
    static final String AUDIT_TOLERANCE = "DIM_TOLERANCE";
    static final String AUDIT_BAND = "DIM_BAND_SCHEME";
    static final String AUDIT_WEIGHT = "DIM_THEORY_WEIGHT";
    /** 容差不是这个包的表里的一行，变更日志和审计里用参数的编码指它。 */
    static final String TOLERANCE_KEY = "ingest.outerDiameterToleranceMm";
    private static final int SORT_STEP = 10;

    private final CategoryDirectory categories;
    private final JdbcDimensionStore store;
    private final JdbcDimensionChangeLogStore changeLogs;
    private final Supplier<BigDecimal> tolerance;
    private final TransactionTemplate bizTransaction;
    private final IdGenerator idGenerator;
    private final AuditLogger auditLogger;
    private final ApplicationEventPublisher events;

    /**
     * @param tolerance 此刻生效的外径匹配容差（毫米），从参数中心读
     */
    public DimensionChangeService(CategoryDirectory categories, JdbcDimensionStore store,
            JdbcDimensionChangeLogStore changeLogs, Supplier<BigDecimal> tolerance,
            TransactionTemplate bizTransaction, IdGenerator idGenerator, AuditLogger auditLogger,
            ApplicationEventPublisher events) {
        this.categories = categories;
        this.store = store;
        this.changeLogs = changeLogs;
        this.tolerance = tolerance;
        this.bizTransaction = bizTransaction;
        this.idGenerator = idGenerator;
        this.auditLogger = auditLogger;
        this.events = events;
    }

    /**
     * 生效以后的结果。
     *
     * @param logId    这次变更在变更日志里的标识；归一回补批次用它引用这次变更
     * @param objectId 新增或改动的那一行的标识（标准取值、别名、对照表的行、合并组、分段、理论重量）；容差调整为 null
     */
    public record Outcome(long logId, Long objectId) {
    }

    /** 按现在的数据校验一个改动，不合规则就抛出带错误码的异常。不改任何东西。 */
    public void check(DimensionChange change) {
        plan(change);
    }

    /**
     * 让一个改动生效。操作主体要么是登录的人，要么由调用方用 {@code AuditActors.runAs} 指定（定时任务），都没有时审计会拒绝。
     */
    public Outcome apply(DimensionChange change, DimensionChangeContext context) {
        Objects.requireNonNull(context, "context");
        Plan plan = plan(change);
        long logId = idGenerator.nextId();
        LogLine line = plan.log;
        AuditEvent.Builder builder = AuditEvent.of(AuditAction.MASTER_DATA_CHANGE)
                .object(plan.auditType, plan.auditId).summary(plan.summary).reason(context.reason())
                .refNo(context.changeRef()).before(plan.before).after(plan.after);
        if (line.enterpriseId != StdAlias.ALL_ENTERPRISES) {
            // 只对一家企业起作用的写法：动的是这家企业的数据怎么归一，留痕里填被操作的企业
            builder.targetEnterprise(line.enterpriseId);
        }
        auditLogger.run(builder.build(), operation -> {
            try {
                bizTransaction.executeWithoutResult(tx -> {
                    plan.writes.accept(context);
                    changeLogs.insert(new DimensionChangeLogEntry(logId, line.type, line.fromPending,
                            line.objectType, line.objectId, line.objectName, line.productId, line.dimId,
                            line.enterpriseId, line.rawText, line.targetCode, line.history, line.content,
                            context.impact(), context.changeRef(), context.operatorName(), context.reviewedAt(),
                            null), context.operatorId());
                });
            } catch (DuplicateKeyException e) {
                throw new BizException(plan.onDuplicate, plan.onDuplicate.message(), e);
            }
        });
        events.publishEvent(new DimensionEvent(logId, line.type, line.objectType, line.productId, line.dimId,
                line.targetCode, line.history, line.fromPending, context.changeRef()));
        return new Outcome(logId, plan.objectId);
    }

    // ---------------------------------------------------------------- 一个改动要做的事

    /** 变更日志的一行。 */
    private static final class LogLine {
        private ChangeType type;
        private boolean fromPending;
        private ObjectType objectType;
        private String objectId;
        private String objectName;
        private long productId;
        private long dimId;
        private long enterpriseId;
        private String rawText;
        private String targetCode;
        private HistoryHandling history = HistoryHandling.NONE;
        private String content;
    }

    /** 校验过的一个改动：怎么留痕、在事务里写什么、变更日志记什么。 */
    private static final class Plan {
        private String auditType;
        private String auditId;
        private String summary;
        private AuditValues before = AuditValues.none();
        private AuditValues after = AuditValues.none();
        private Consumer<DimensionChangeContext> writes;
        private final LogLine log = new LogLine();
        private ErrorCode onDuplicate = DimensionErrorCode.STATE_CHANGED;
        private Long objectId;
    }

    private Plan plan(DimensionChange change) {
        Objects.requireNonNull(change, "change");
        if (change instanceof AddStdValue c) {
            return planAddValue(c);
        }
        if (change instanceof RegisterCandidate c) {
            return planCandidate(c);
        }
        if (change instanceof DropCandidate c) {
            return planDropCandidate(c);
        }
        if (change instanceof SetStdValueStatus c) {
            return planValueStatus(c);
        }
        if (change instanceof AddAlias c) {
            return planAddAlias(c);
        }
        if (change instanceof RemoveAlias c) {
            return planRemoveAlias(c);
        }
        if (change instanceof AddDnEntry c) {
            return planAddDnEntry(c);
        }
        if (change instanceof RemoveDnEntry c) {
            return planRemoveDnEntry(c);
        }
        if (change instanceof SaveMergeGroup c) {
            return planSaveGroup(c);
        }
        if (change instanceof DissolveMergeGroup c) {
            return planDissolveGroup(c);
        }
        if (change instanceof AdjustTolerance c) {
            return planTolerance(c);
        }
        if (change instanceof PublishBandScheme c) {
            return planBandScheme(c);
        }
        return planWeight((SaveTheoryWeight) change);
    }

    // ---------------------------------------------------------------- 品名和维度

    /** 一个品名的一个维度：品名、模板里的维度、起作用的那一行定义补充。 */
    private record DimOf(ProductInfo info, DimensionTemplate.Dim dim, DimDef def) {

        String productName() {
            return info.product().name();
        }

        /** 这个维度的取值叫什么：规格清单里的叫“规格”，取值表里的叫维度名加“取值”。 */
        String noun() {
            return def.valueSource() == DimDef.ValueSource.SPEC_LIST ? "标准规格" : dim.name() + "的标准取值";
        }
    }

    private DimOf dimOf(long productId, long dimId) {
        ProductInfo info = categories.product(productId)
                .orElseThrow(() -> new BizException(CategoryErrorCode.PRODUCT_NOT_FOUND));
        if (info.product().longTail()) {
            throw new BizException(DimensionErrorCode.DIM_NOT_FOUND,
                    DimensionErrorCode.DIM_NOT_FOUND.message() + "：“其他品名”归口只参与大类级聚合，不维护维度的取值");
        }
        DimensionTemplate.Dim dim = info.template().dims().stream().filter(d -> d.dimId() == dimId).findFirst()
                .orElseThrow(() -> new BizException(DimensionErrorCode.DIM_NOT_FOUND));
        List<DimDef> defs = store.defsOf(List.of(dimId), productId);
        DimDef def = defs.stream().filter(d -> d.productId() == productId).findFirst()
                .or(() -> defs.stream().filter(d -> d.productId() == 0).findFirst())
                .orElseThrow(() -> new BizException(DimensionErrorCode.DIM_NOT_FOUND));
        return new DimOf(info, dim, def);
    }

    // ---------------------------------------------------------------- 标准规格和标准取值

    private Plan planAddValue(AddStdValue c) {
        DimOf at = dimOf(c.productId(), c.dimId());
        ValueDraft draft = DimensionRules.valueDraft(at.def(), c.value(), c.displayName());
        String pendingText = c.pendingText() == null ? null : DimensionRules.aliasText(c.pendingText());
        if (c.enterpriseCount() != null && c.enterpriseCount() < 0) {
            throw DimensionRules.invalid("企业数不能是负数");
        }
        if (at.def().specNorm() == DimDef.SpecNorm.NOMINAL_DN) {
            requireDn(store.allDnEntries(), draft.code());
        }
        Optional<StdValue> existing = store.findValueByKey(c.productId(), c.dimId(), draft.matchKey());
        if (existing.isPresent() && existing.get().status() != StdValue.Status.CANDIDATE) {
            throw new BizException(DimensionErrorCode.VALUE_CONFLICT, DimensionErrorCode.VALUE_CONFLICT.message()
                    + (existing.get().enabled() ? "" : "：它现在是停用的，启用它就可以"));
        }
        if (store.aliasesByKey(c.productId(), c.dimId(), draft.matchKey()).stream()
                .anyMatch(a -> a.enterpriseId() == StdAlias.ALL_ENTERPRISES)) {
            throw new BizException(DimensionErrorCode.ALIAS_CONFLICT, DimensionErrorCode.ALIAS_CONFLICT.message()
                    + "：这种写法已经登记成了别的取值的别名，先去掉那个别名");
        }
        boolean spec = at.def().valueSource() == DimDef.ValueSource.SPEC_LIST;
        long valueId = existing.map(StdValue::valueId).orElseGet(idGenerator::nextId);
        int sortNo = existing.map(StdValue::sortNo).orElseGet(() -> nextSortNo(c.productId(), c.dimId()));
        StdValue next = new StdValue(valueId, c.productId(), c.dimId(), draft.code(), draft.matchKey(),
                draft.numValue(), draft.displayName(), sortNo, StdValue.Status.ENABLED, 0);

        Plan plan = new Plan();
        plan.auditType = AUDIT_VALUE;
        plan.auditId = Long.toString(valueId);
        plan.summary = existing.isPresent() ? "候选取值入表" : spec ? "标准规格清单新增规格" : "标准取值表新增取值";
        plan.before = existing.map(v -> valueValues(at, v)).orElse(AuditValues.none());
        plan.after = valueValues(at, next);
        plan.onDuplicate = DimensionErrorCode.VALUE_CONFLICT;
        plan.objectId = valueId;
        plan.writes = ctx -> {
            if (existing.isPresent()) {
                if (!store.updateValue(next, existing.get().rowVersion(), ctx.operatorId())) {
                    throw new BizException(DimensionErrorCode.STATE_CHANGED);
                }
            } else {
                store.insertValue(next, ctx.operatorId());
            }
        };
        LogLine log = valueLog(plan, at, next, spec ? ChangeType.SPEC_ADD : ChangeType.VALUE_ADD);
        log.fromPending = pendingText != null;
        log.rawText = pendingText != null ? pendingText : draft.code();
        // PRD 08 第 1.7 节：清单新增规格在历史回补的范围内；取值表的变更不在，只能另行申请重算
        log.history = spec ? HistoryHandling.BACKFILL : HistoryHandling.RECALC;
        log.content = at.productName() + "的" + at.noun() + "新增“" + draft.displayName() + "”"
                + (existing.isPresent() ? "（候选入表）" : "")
                + (pendingText == null ? "" : "；待归一的写法“" + pendingText + "”归到它")
                + (c.enterpriseCount() == null ? "" : "；评审时上传过它的企业 " + c.enterpriseCount() + " 家");
        return plan;
    }

    private Plan planCandidate(RegisterCandidate c) {
        DimOf at = dimOf(c.productId(), c.dimId());
        if (at.def().valueSource() != DimDef.ValueSource.VALUE_TABLE) {
            throw new BizException(DimensionErrorCode.VALUE_SOURCE_NOT_LISTED,
                    DimensionErrorCode.VALUE_SOURCE_NOT_LISTED.message() + "：只有标准取值表的维度有候选取值，规格对不上清单的进待归一队列");
        }
        ValueDraft draft = DimensionRules.valueDraft(at.def(), c.value(), null);
        if (store.findValueByKey(c.productId(), c.dimId(), draft.matchKey()).isPresent()) {
            throw new BizException(DimensionErrorCode.VALUE_CONFLICT);
        }
        long valueId = idGenerator.nextId();
        StdValue next = new StdValue(valueId, c.productId(), c.dimId(), draft.code(), draft.matchKey(),
                draft.numValue(), draft.displayName(), nextSortNo(c.productId(), c.dimId()),
                StdValue.Status.CANDIDATE, 0);

        Plan plan = new Plan();
        plan.auditType = AUDIT_VALUE;
        plan.auditId = Long.toString(valueId);
        plan.summary = "登记候选取值";
        plan.after = valueValues(at, next);
        plan.onDuplicate = DimensionErrorCode.VALUE_CONFLICT;
        plan.objectId = valueId;
        plan.writes = ctx -> store.insertValue(next, ctx.operatorId());
        LogLine log = valueLog(plan, at, next, ChangeType.CANDIDATE_ADD);
        log.rawText = draft.code();
        log.content = at.productName() + "的" + at.dim().name() + "登记候选取值“" + draft.displayName() + "”";
        return plan;
    }

    private Plan planDropCandidate(DropCandidate c) {
        StdValue current = requireValue(c.valueId());
        if (current.status() != StdValue.Status.CANDIDATE) {
            throw new BizException(DimensionErrorCode.VALUE_STATUS_INVALID,
                    DimensionErrorCode.VALUE_STATUS_INVALID.message() + "：只有候选的能忽略");
        }
        DimOf at = dimOf(current.productId(), current.dimId());

        Plan plan = new Plan();
        plan.auditType = AUDIT_VALUE;
        plan.auditId = Long.toString(current.valueId());
        plan.summary = "忽略候选取值";
        plan.before = valueValues(at, current);
        plan.objectId = current.valueId();
        plan.writes = ctx -> {
            if (!store.deleteCandidate(current.valueId(), current.rowVersion())) {
                throw new BizException(DimensionErrorCode.STATE_CHANGED);
            }
        };
        LogLine log = valueLog(plan, at, current, ChangeType.CANDIDATE_DROP);
        log.targetCode = null;
        log.rawText = current.code();
        log.content = at.productName() + "的" + at.dim().name() + "忽略候选取值“" + current.displayName() + "”";
        return plan;
    }

    private Plan planValueStatus(SetStdValueStatus c) {
        StdValue current = requireValue(c.valueId());
        if (current.status() == StdValue.Status.CANDIDATE) {
            throw new BizException(DimensionErrorCode.VALUE_STATUS_INVALID,
                    DimensionErrorCode.VALUE_STATUS_INVALID.message() + "：候选的要先入表");
        }
        if (current.enabled() == c.enabled()) {
            throw new BizException(DimensionErrorCode.NO_CHANGE);
        }
        DimOf at = dimOf(current.productId(), current.dimId());
        if (!c.enabled() && at.def().specNorm().mergeable()
                && store.mergeGroupsOf(at.def().specNorm()).stream().flatMap(g -> g.members().stream())
                        .anyMatch(m -> SpecKeys.key(m).equals(current.matchKey()))) {
            throw new BizException(DimensionErrorCode.VALUE_IN_MERGE_GROUP);
        }
        StdValue next = new StdValue(current.valueId(), current.productId(), current.dimId(), current.code(),
                current.matchKey(), current.numValue(), current.displayName(), current.sortNo(),
                c.enabled() ? StdValue.Status.ENABLED : StdValue.Status.DISABLED, current.rowVersion());

        Plan plan = new Plan();
        plan.auditType = AUDIT_VALUE;
        plan.auditId = Long.toString(current.valueId());
        plan.summary = c.enabled() ? "启用标准规格或取值" : "停用标准规格或取值";
        plan.before = valueValues(at, current);
        plan.after = valueValues(at, next);
        plan.objectId = current.valueId();
        plan.writes = ctx -> {
            if (!store.updateValue(next, current.rowVersion(), ctx.operatorId())) {
                throw new BizException(DimensionErrorCode.STATE_CHANGED);
            }
        };
        LogLine log = valueLog(plan, at, next, c.enabled() ? ChangeType.VALUE_ENABLE : ChangeType.VALUE_DISABLE);
        // 启用、停用是嵌套的变更（从“其他”里拆出来、并回去），默认不重算，可以申请（PV-110、PV-128）
        log.history = HistoryHandling.RECALC;
        log.content = at.productName() + "的" + at.noun() + "“" + current.displayName() + "”"
                + (c.enabled() ? "启用" : "停用");
        return plan;
    }

    private StdValue requireValue(long valueId) {
        return store.findValue(valueId).orElseThrow(() -> new BizException(DimensionErrorCode.VALUE_NOT_FOUND));
    }

    private int nextSortNo(long productId, long dimId) {
        return store.valuesOf(productId).stream().filter(v -> v.dimId() == dimId).mapToInt(StdValue::sortNo).max()
                .orElse(0) + SORT_STEP;
    }

    private static LogLine valueLog(Plan plan, DimOf at, StdValue value, ChangeType type) {
        LogLine log = plan.log;
        log.type = type;
        log.objectType = ObjectType.STD_VALUE;
        log.objectId = Long.toString(value.valueId());
        log.objectName = at.productName() + " " + value.code();
        log.productId = value.productId();
        log.dimId = value.dimId();
        log.targetCode = value.code();
        return log;
    }

    private static AuditValues valueValues(DimOf at, StdValue v) {
        return AuditValues.builder().platformParam("品名", at.productName()).platformParam("维度", at.dim().name())
                .platformParam("标准写法", v.code()).platformParam("显示的写法", v.displayName())
                .platformParam("状态", v.status().name()).build();
    }

    // ---------------------------------------------------------------- 别名和等价写法

    private Plan planAddAlias(AddAlias c) {
        StdValue target = requireValue(c.valueId());
        if (!target.enabled()) {
            throw new BizException(DimensionErrorCode.VALUE_STATUS_INVALID,
                    DimensionErrorCode.VALUE_STATUS_INVALID.message() + "：只能对到已启用的标准规格或取值");
        }
        String text = DimensionRules.aliasText(c.aliasText());
        long enterpriseId = DimensionRules.enterpriseScope(c.enterpriseId());
        String key = SpecKeys.key(text);
        DimOf at = dimOf(target.productId(), target.dimId());
        if (store.findValueByKey(target.productId(), target.dimId(), key)
                .filter(v -> v.status() != StdValue.Status.CANDIDATE).isPresent()) {
            throw new BizException(DimensionErrorCode.ALIAS_CONFLICT,
                    DimensionErrorCode.ALIAS_CONFLICT.message() + "：它本身就是一个标准写法");
        }
        if (store.aliasesByKey(target.productId(), target.dimId(), key).stream()
                .anyMatch(a -> a.enterpriseId() == enterpriseId)) {
            throw new BizException(DimensionErrorCode.ALIAS_CONFLICT);
        }
        long aliasId = idGenerator.nextId();
        StdAlias alias = new StdAlias(aliasId, target.productId(), target.dimId(), key, enterpriseId, text,
                target.valueId());
        boolean spec = at.def().valueSource() == DimDef.ValueSource.SPEC_LIST;

        Plan plan = new Plan();
        plan.auditType = AUDIT_ALIAS;
        plan.auditId = Long.toString(aliasId);
        plan.summary = spec ? "登记标准规格的别名" : "登记标准取值的等价写法";
        plan.after = aliasValues(at, alias, target);
        plan.onDuplicate = DimensionErrorCode.ALIAS_CONFLICT;
        plan.objectId = aliasId;
        plan.writes = ctx -> store.insertAlias(alias, ctx.operatorId());
        LogLine log = aliasLog(plan, at, alias, target, ChangeType.ALIAS_ADD);
        log.fromPending = c.fromPending();
        // 待归一的写法经处理以后归到一个规格，在历史回补的范围内；取值表的等价写法不在
        log.history = spec ? HistoryHandling.BACKFILL : HistoryHandling.RECALC;
        log.content = at.productName() + "：写法“" + text + "”对到" + at.noun() + "“" + target.displayName() + "”"
                + (enterpriseId == StdAlias.ALL_ENTERPRISES ? "" : "，只对企业 " + enterpriseId + " 起作用");
        return plan;
    }

    private Plan planRemoveAlias(RemoveAlias c) {
        StdAlias alias = store.findAlias(c.aliasId())
                .orElseThrow(() -> new BizException(DimensionErrorCode.ALIAS_NOT_FOUND));
        StdValue target = requireValue(alias.valueId());
        DimOf at = dimOf(alias.productId(), alias.dimId());

        Plan plan = new Plan();
        plan.auditType = AUDIT_ALIAS;
        plan.auditId = Long.toString(alias.aliasId());
        plan.summary = "去掉别名";
        plan.before = aliasValues(at, alias, target);
        plan.objectId = alias.aliasId();
        plan.writes = ctx -> {
            if (!store.deleteAlias(alias.aliasId())) {
                throw new BizException(DimensionErrorCode.STATE_CHANGED);
            }
        };
        LogLine log = aliasLog(plan, at, alias, target, ChangeType.ALIAS_REMOVE);
        log.targetCode = null;
        log.content = at.productName() + "：去掉写法“" + alias.aliasText() + "”（原来对到“" + target.displayName()
                + "”）；这种写法之后的数据不再自动归一，已经入库的不动";
        return plan;
    }

    private static LogLine aliasLog(Plan plan, DimOf at, StdAlias alias, StdValue target, ChangeType type) {
        LogLine log = plan.log;
        log.type = type;
        log.objectType = ObjectType.ALIAS;
        log.objectId = Long.toString(alias.aliasId());
        log.objectName = at.productName() + " " + alias.aliasText();
        log.productId = alias.productId();
        log.dimId = alias.dimId();
        log.enterpriseId = alias.enterpriseId();
        log.rawText = alias.aliasText();
        log.targetCode = target.code();
        return log;
    }

    private static AuditValues aliasValues(DimOf at, StdAlias alias, StdValue target) {
        return AuditValues.builder().platformParam("品名", at.productName()).platformParam("维度", at.dim().name())
                .platformParam("写法", alias.aliasText()).platformParam("对到", target.code())
                .platformParam("只对哪家企业", alias.enterpriseId() == StdAlias.ALL_ENTERPRISES ? "全部企业"
                        : Long.toString(alias.enterpriseId())).build();
    }

    // ---------------------------------------------------------------- 公称口径与外径对照表、容差

    private Plan planAddDnEntry(AddDnEntry c) {
        String dn = DimensionRules.dnCode(c.dnCode());
        if (c.kind() == null) {
            throw DimensionRules.invalid("要说明是标准外径、外径写法还是英制俗称");
        }
        List<DnEntry> entries = store.allDnEntries();
        boolean known = entries.stream().anyMatch(e -> e.dnCode().equals(dn) && e.kind() == DnEntry.Kind.STD_OD);
        if (c.kind() == DnEntry.Kind.STD_OD && known) {
            throw new BizException(DimensionErrorCode.DN_STD_OD_FIXED);
        }
        if (c.kind() != DnEntry.Kind.STD_OD && !known) {
            throw new BizException(DimensionErrorCode.DN_NOT_FOUND);
        }
        BigDecimal number = null;
        String text;
        String key;
        if (c.kind() == DnEntry.Kind.INCH) {
            text = DimensionRules.inchName(c.text());
            key = SpecKeys.inchKey(text);
        } else {
            number = DimensionRules.outerDiameter(c.text());
            text = SpecKeys.plain(number);
            key = SpecKeys.odKey(number);
        }
        if (entries.stream().anyMatch(e -> e.matchKey().equals(key))) {
            throw new BizException(DimensionErrorCode.DN_ENTRY_CONFLICT);
        }
        long mapId = idGenerator.nextId();
        DnEntry entry = new DnEntry(mapId, dn, c.kind(), key, text, number);
        if (c.kind().outerDiameter()) {
            List<DnEntry> all = new ArrayList<>(entries);
            all.add(entry);
            DimensionRules.outerDiametersApart(all, tolerance.get());
        }

        Plan plan = new Plan();
        plan.auditType = AUDIT_DN;
        plan.auditId = Long.toString(mapId);
        plan.summary = c.kind() == DnEntry.Kind.STD_OD ? "对照表新增公称口径" : "对照表新增写法";
        plan.after = dnValues(entry);
        plan.onDuplicate = DimensionErrorCode.DN_ENTRY_CONFLICT;
        plan.objectId = mapId;
        plan.writes = ctx -> store.insertDnEntry(entry, ctx.operatorId());
        LogLine log = dnLog(plan, entry, ChangeType.DN_ENTRY_ADD);
        log.fromPending = c.fromPending();
        log.targetCode = dn;
        // 对照表新增写法在历史回补的范围内（PRD 08 第 1.7 节）
        log.history = HistoryHandling.BACKFILL;
        log.content = switch (c.kind()) {
            case STD_OD -> "对照表新增公称口径 " + dn + "，标准外径 " + text + " 毫米";
            case OD -> "对照表新增外径写法：" + text + " 归到 " + dn;
            case INCH -> "对照表新增英制或俗称：“" + text + "”归到 " + dn;
        };
        return plan;
    }

    private Plan planRemoveDnEntry(RemoveDnEntry c) {
        DnEntry entry = store.findDnEntry(c.mapId())
                .orElseThrow(() -> new BizException(DimensionErrorCode.DN_ENTRY_NOT_FOUND));
        if (entry.kind() == DnEntry.Kind.STD_OD) {
            throw new BizException(DimensionErrorCode.DN_STD_OD_FIXED);
        }

        Plan plan = new Plan();
        plan.auditType = AUDIT_DN;
        plan.auditId = Long.toString(entry.mapId());
        plan.summary = "对照表去掉写法";
        plan.before = dnValues(entry);
        plan.objectId = entry.mapId();
        plan.writes = ctx -> {
            if (!store.deleteDnEntry(entry.mapId())) {
                throw new BizException(DimensionErrorCode.STATE_CHANGED);
            }
        };
        LogLine log = dnLog(plan, entry, ChangeType.DN_ENTRY_REMOVE);
        log.content = "对照表去掉“" + entry.text() + "”（原来归到 " + entry.dnCode()
                + "）；这种写法之后的数据进入待归一队列，已经入库的不动";
        return plan;
    }

    private static void requireDn(List<DnEntry> entries, String dnCode) {
        if (entries.stream().noneMatch(e -> e.dnCode().equals(dnCode) && e.kind() == DnEntry.Kind.STD_OD)) {
            throw new BizException(DimensionErrorCode.DN_NOT_FOUND,
                    DimensionErrorCode.DN_NOT_FOUND.message() + "：先在对照表里新增它和它的标准外径");
        }
    }

    private static LogLine dnLog(Plan plan, DnEntry entry, ChangeType type) {
        LogLine log = plan.log;
        log.type = type;
        log.objectType = ObjectType.DN_MAP;
        log.objectId = Long.toString(entry.mapId());
        log.objectName = entry.dnCode() + " " + entry.text();
        log.rawText = entry.text();
        return log;
    }

    private static AuditValues dnValues(DnEntry entry) {
        return AuditValues.builder().platformParam("公称口径", entry.dnCode())
                .platformParam("类型", entry.kind().name()).platformParam("写法", entry.text()).build();
    }

    private Plan planTolerance(AdjustTolerance c) {
        BigDecimal previous = DimensionRules.tolerance(c.previous());
        BigDecimal current = DimensionRules.tolerance(c.current());
        if (previous.compareTo(current) == 0) {
            throw new BizException(DimensionErrorCode.NO_CHANGE);
        }
        DimensionRules.outerDiametersApart(store.allDnEntries(), current);
        boolean smaller = current.compareTo(previous) < 0;

        Plan plan = new Plan();
        plan.auditType = AUDIT_TOLERANCE;
        plan.auditId = TOLERANCE_KEY;
        plan.summary = "调整外径匹配容差";
        plan.before = AuditValues.builder().platformParam("外径匹配容差（毫米）", SpecKeys.plain(previous)).build();
        plan.after = AuditValues.builder().platformParam("外径匹配容差（毫米）", SpecKeys.plain(current)).build();
        // 容差的值在参数中心，这里没有要改的行，只记变更日志
        plan.writes = ctx -> { };
        LogLine log = plan.log;
        log.type = ChangeType.TOLERANCE_ADJUST;
        log.objectType = ObjectType.TOLERANCE;
        log.objectId = TOLERANCE_KEY;
        log.objectName = "外径匹配容差";
        log.rawText = SpecKeys.plain(previous);
        log.targetCode = SpecKeys.plain(current);
        log.history = smaller ? HistoryHandling.KEEP : HistoryHandling.BACKFILL;
        log.content = "外径匹配容差由 ±" + SpecKeys.plain(previous) + " 调到 ±" + SpecKeys.plain(current) + " 毫米"
                + (smaller ? "（调小）：已经入库的数据不移出，只对之后的数据起作用"
                        : "（调大）：新对得上的待归一数据自动归入，历史数据等回补批次");
        return plan;
    }

    // ---------------------------------------------------------------- 规格合并组

    private Plan planSaveGroup(SaveMergeGroup c) {
        List<String> members = DimensionRules.groupMembers(c.family(), c.members());
        List<String> keys = members.stream().map(SpecKeys::key).toList();
        List<MergeGroup> groups = store.mergeGroupsOf(c.family());
        MergeGroup current = null;
        if (c.groupId() != null) {
            current = groups.stream().filter(g -> g.groupId() == c.groupId()).findFirst()
                    .orElseThrow(() -> new BizException(DimensionErrorCode.MERGE_GROUP_NOT_FOUND));
            if (current.members().equals(members)) {
                throw new BizException(DimensionErrorCode.NO_CHANGE);
            }
        }
        for (MergeGroup other : groups) {
            if (current != null && other.groupId() == current.groupId()) {
                continue;
            }
            for (String member : other.members()) {
                if (keys.contains(SpecKeys.key(member))) {
                    throw new BizException(DimensionErrorCode.MERGE_GROUP_INVALID,
                            DimensionErrorCode.MERGE_GROUP_INVALID.message() + "：规格 " + member + " 已经在合并组“"
                                    + other.name() + "”里，一个规格只能属于一个组");
                }
            }
        }
        requireListed(c.family(), members, keys);
        long groupId = current == null ? idGenerator.nextId() : current.groupId();
        MergeGroup next = new MergeGroup(groupId, c.family(), members);
        MergeGroup before = current;

        Plan plan = new Plan();
        plan.auditType = AUDIT_GROUP;
        plan.auditId = Long.toString(groupId);
        plan.summary = before == null ? "新建规格合并组" : "调整规格合并组";
        plan.before = before == null ? AuditValues.none() : groupValues(before);
        plan.after = groupValues(next);
        plan.onDuplicate = DimensionErrorCode.MERGE_GROUP_INVALID;
        plan.objectId = groupId;
        plan.writes = ctx -> {
            // 先去掉原来的成员再放新的；去掉的行数和校验时看到的对不上，就是这个组被别的变更改过
            int expected = before == null ? 0 : before.members().size();
            if (store.deleteMergeGroup(c.family(), groupId) != expected) {
                throw new BizException(DimensionErrorCode.STATE_CHANGED);
            }
            store.replaceMergeGroup(c.family(), groupId, members, keys, ctx.operatorId());
        };
        LogLine log = groupLog(plan, next, ChangeType.MERGE_GROUP_SAVE);
        log.rawText = before == null ? null : before.name();
        log.targetCode = next.name();
        log.content = before == null ? "新建规格合并组“" + next.name() + "”：组内规格合成一行"
                : "规格合并组“" + before.name() + "”调整为“" + next.name() + "”";
        return plan;
    }

    /** 合并组的成员要是这个品名族里至少一个品名的已启用的标准规格。 */
    private void requireListed(DimDef.SpecNorm family, List<String> members, List<String> keys) {
        List<DimDef> familyDefs = store.allDefs().stream()
                .filter(d -> d.specNorm() == family && d.productId() != 0).toList();
        List<String> listed = new ArrayList<>();
        familyDefs.stream().map(DimDef::dimId).distinct().forEach(dimId -> store.valuesByKeys(
                familyDefs.stream().filter(d -> d.dimId() == dimId).map(DimDef::productId).toList(), dimId, keys)
                .stream().filter(StdValue::enabled).map(StdValue::matchKey).forEach(listed::add));
        for (int i = 0; i < members.size(); i++) {
            if (!listed.contains(keys.get(i))) {
                throw new BizException(DimensionErrorCode.MERGE_GROUP_INVALID,
                        DimensionErrorCode.MERGE_GROUP_INVALID.message() + "：规格 " + members.get(i)
                                + " 不在这个品名族任何一个品名的标准规格清单里");
            }
        }
    }

    private Plan planDissolveGroup(DissolveMergeGroup c) {
        if (c.family() == null || !c.family().mergeable()) {
            throw new BizException(DimensionErrorCode.MERGE_GROUP_NOT_FOUND);
        }
        MergeGroup current = store.mergeGroupsOf(c.family()).stream().filter(g -> g.groupId() == c.groupId())
                .findFirst().orElseThrow(() -> new BizException(DimensionErrorCode.MERGE_GROUP_NOT_FOUND));

        Plan plan = new Plan();
        plan.auditType = AUDIT_GROUP;
        plan.auditId = Long.toString(current.groupId());
        plan.summary = "解散规格合并组";
        plan.before = groupValues(current);
        plan.objectId = current.groupId();
        plan.writes = ctx -> {
            if (store.deleteMergeGroup(c.family(), current.groupId()) != current.members().size()) {
                throw new BizException(DimensionErrorCode.STATE_CHANGED);
            }
        };
        LogLine log = groupLog(plan, current, ChangeType.MERGE_GROUP_DISSOLVE);
        log.rawText = current.name();
        log.content = "解散规格合并组“" + current.name() + "”：组内规格各自成行";
        return plan;
    }

    private static LogLine groupLog(Plan plan, MergeGroup group, ChangeType type) {
        LogLine log = plan.log;
        log.type = type;
        log.objectType = ObjectType.MERGE_GROUP;
        log.objectId = Long.toString(group.groupId());
        log.objectName = group.name();
        // 合并组的调整不在历史回补的范围内：默认不重算，新建和解散可以申请重算（PV-128）
        log.history = HistoryHandling.RECALC;
        return log;
    }

    private static AuditValues groupValues(MergeGroup group) {
        return AuditValues.builder().platformParam("品名族", group.family().name())
                .platformParam("成员", String.join(",", group.members())).build();
    }

    // ---------------------------------------------------------------- 分段字典

    private Plan planBandScheme(PublishBandScheme c) {
        DimOf at = dimOf(c.productId(), c.dimId());
        if (at.def().discloseMode() != DimDef.DiscloseMode.BANDED) {
            throw new BizException(DimensionErrorCode.BAND_NOT_APPLICABLE,
                    DimensionErrorCode.BAND_NOT_APPLICABLE.message() + "：管材、板材不分段，按实际取值");
        }
        if (c.kind() == null || c.effectiveDate() == null) {
            throw DimensionRules.invalid("要说明怎么分段和生效日期");
        }
        if (at.def().valueSource() == DimDef.ValueSource.PRODUCT_DIM2) {
            Product.Dim2Type dim2 = at.info().product().dim2Type();
            if (dim2 == null) {
                throw new BizException(DimensionErrorCode.BAND_NOT_APPLICABLE,
                        DimensionErrorCode.BAND_NOT_APPLICABLE.message() + "：这个品名还没有配置第二维度");
            }
            BandScheme.Kind required = dim2 == Product.Dim2Type.KG ? BandScheme.Kind.RATIO : BandScheme.Kind.CUT;
            if (c.kind() != required) {
                throw new BizException(DimensionErrorCode.BAND_NOT_APPLICABLE,
                        DimensionErrorCode.BAND_NOT_APPLICABLE.message() + (dim2 == Product.Dim2Type.KG
                                ? "：公斤段按“实际单重 ÷ 理论单重”的比值分段" : "：负差段按负差率的分段点分段"));
            }
        } else if (c.kind() == BandScheme.Kind.RATIO) {
            throw new BizException(DimensionErrorCode.BAND_NOT_APPLICABLE,
                    DimensionErrorCode.BAND_NOT_APPLICABLE.message() + "：只有公斤段按比值分段");
        }
        List<BandScheme.Band> bands = DimensionRules.bands(c.kind(), c.bands());
        Optional<BandScheme> current = store.latestScheme(c.productId(), c.dimId());
        if (current.isPresent() && DimensionRules.sameBands(current.get(), c.kind(), bands)) {
            throw new BizException(DimensionErrorCode.NO_CHANGE);
        }
        long schemeId = idGenerator.nextId();
        List<BandScheme.Band> withIds = bands.stream().map(b -> new BandScheme.Band(idGenerator.nextId(), b.seq(),
                b.name(), b.lower(), b.upper(), b.members())).toList();
        int version = current.map(s -> s.versionNo() + 1).orElse(1);
        BandScheme next = new BandScheme(schemeId, c.productId(), c.dimId(), c.kind(), version, c.effectiveDate(),
                true, withIds);

        Plan plan = new Plan();
        plan.auditType = AUDIT_BAND;
        plan.auditId = Long.toString(schemeId);
        plan.summary = "分段字典发布新版本";
        plan.before = current.map(s -> schemeValues(at, s)).orElse(AuditValues.none());
        plan.after = schemeValues(at, next);
        plan.objectId = schemeId;
        plan.writes = ctx -> {
            if (current.isPresent() && !store.retireScheme(current.get().schemeId())) {
                throw new BizException(DimensionErrorCode.STATE_CHANGED);
            }
            store.insertScheme(next, ctx.operatorId());
        };
        LogLine log = plan.log;
        log.type = ChangeType.BAND_PUBLISH;
        log.objectType = ObjectType.BAND_SCHEME;
        log.objectId = Long.toString(schemeId);
        log.objectName = at.productName() + " " + at.dim().name();
        log.productId = c.productId();
        log.dimId = c.dimId();
        // 分段字典的变更默认不重算历史，新旧分段互相嵌套时可以申请（PV-91）
        log.history = HistoryHandling.RECALC;
        log.content = at.productName() + "的" + at.dim().name() + "分段发布第 " + version + " 版（"
                + c.effectiveDate() + " 生效）：" + String.join("、", withIds.stream().map(BandScheme.Band::name).toList());
        return plan;
    }

    private static AuditValues schemeValues(DimOf at, BandScheme scheme) {
        return AuditValues.builder().platformParam("品名", at.productName()).platformParam("维度", at.dim().name())
                .platformParam("分段方式", scheme.kind().name())
                .platformParam("版本", Integer.toString(scheme.versionNo())).put("生效日期", scheme.effectiveDate())
                .platformParam("各段", String.join(",", scheme.bands().stream().map(BandScheme.Band::name).toList()))
                .build();
    }

    // ---------------------------------------------------------------- 理论重量

    private Plan planWeight(SaveTheoryWeight c) {
        ProductInfo info = categories.product(c.productId())
                .orElseThrow(() -> new BizException(CategoryErrorCode.PRODUCT_NOT_FOUND));
        if (!info.template().section() || info.product().longTail()) {
            throw new BizException(DimensionErrorCode.THEORY_WEIGHT_NOT_APPLICABLE);
        }
        String model = DimensionRules.modelCode(c.modelCode());
        BigDecimal kg = DimensionRules.kgPerMeter(c.kgPerMeter());
        String standard = DimensionRules.standard(c.standard());
        String key = SpecKeys.key(model);
        Optional<TheoryWeight> current = store.findWeight(c.productId(), key);
        if (current.isPresent() && current.get().kgPerMeter().compareTo(kg) == 0
                && Objects.equals(current.get().standard(), standard)) {
            throw new BizException(DimensionErrorCode.NO_CHANGE);
        }
        long weightId = current.map(TheoryWeight::weightId).orElseGet(idGenerator::nextId);
        TheoryWeight next = new TheoryWeight(weightId, c.productId(), current.map(TheoryWeight::modelCode).orElse(model),
                key, kg, standard, 0);
        String name = info.product().name();

        Plan plan = new Plan();
        plan.auditType = AUDIT_WEIGHT;
        plan.auditId = Long.toString(weightId);
        plan.summary = current.isPresent() ? "修改理论重量" : "新增理论重量";
        plan.before = current.map(w -> weightValues(name, w)).orElse(AuditValues.none());
        plan.after = weightValues(name, next);
        plan.objectId = weightId;
        plan.writes = ctx -> {
            if (current.isPresent()) {
                if (!store.updateWeight(next, current.get().rowVersion(), ctx.operatorId())) {
                    throw new BizException(DimensionErrorCode.STATE_CHANGED);
                }
            } else {
                store.insertWeight(next, ctx.operatorId());
            }
        };
        LogLine log = plan.log;
        log.type = ChangeType.THEORY_WEIGHT_SAVE;
        log.objectType = ObjectType.THEORY_WEIGHT;
        log.objectId = Long.toString(weightId);
        log.objectName = name + " " + next.modelCode();
        log.productId = c.productId();
        log.rawText = next.modelCode();
        // 公斤段按“实际单重 ÷ 理论单重”归段，理论重量变了归段会变；默认不重算
        log.history = info.product().dim2Type() == Product.Dim2Type.KG ? HistoryHandling.RECALC
                : HistoryHandling.NONE;
        log.content = name + " " + next.modelCode() + " 的理论重量"
                + current.map(w -> "由 " + SpecKeys.plain(w.kgPerMeter()) + " 改为 ").orElse("记为 ")
                + SpecKeys.plain(kg) + " 千克每米" + (standard == null ? "" : "（" + standard + "）");
        return plan;
    }

    private static AuditValues weightValues(String productName, TheoryWeight w) {
        return AuditValues.builder().platformParam("品名", productName).platformParam("型号", w.modelCode())
                .platformParam("每米理论重量（千克）", SpecKeys.plain(w.kgPerMeter()))
                .platformParam("依据的标准", w.standard()).build();
    }
}
