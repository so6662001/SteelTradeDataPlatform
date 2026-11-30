package com.sdp.masterdata.change;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.params.ParamReader;
import com.sdp.common.params.PlatformParams;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.CategoryNode;
import com.sdp.masterdata.category.CategoryDirectory.ProductNode;
import com.sdp.masterdata.change.MasterChangeAudience.QualifiedMill;
import com.sdp.masterdata.change.MasterChangeImpact.AffectedObject;
import com.sdp.masterdata.change.MasterChangeImpact.BackfillPreview;
import com.sdp.masterdata.change.MasterChangeImpact.History;
import com.sdp.masterdata.change.MasterChangeImpact.MillScope;
import com.sdp.masterdata.change.MasterChangeImpact.Permission;
import com.sdp.masterdata.change.MasterChangeImpact.Row;
import com.sdp.masterdata.change.PermissionImpactRules.Plan;
import com.sdp.masterdata.change.PermissionImpactRules.ProductAt;
import com.sdp.masterdata.change.PermissionImpactRules.Shape;
import com.sdp.masterdata.change.persistence.biz.JdbcMasterChangeStore;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 主数据变更单的流程（SM-25）：建草稿、改草稿、放弃、影响评估、返回修改、提交、复核通过、驳回、撤回、驳回和撤回以后退回草稿。
 * 到生效日期的生效在 {@link MasterChangeActivator}。
 *
 * <p>规则：
 * <ul>
 *   <li>状态只按 SM-25 的转换走，每一步都是带条件的更新；改不到行就是别人先动过了（3803）。</li>
 *   <li>草稿只有起草人能改、放弃、评估、提交、撤回；复核的人不能是提交人（服务里判一次，更新的条件里再挡一次）。</li>
 *   <li>影响评估和提交、复核时都按当时的主数据把整张单试做一遍（做完回滚）：有操作不合规则就报那个模块自己的错误码。</li>
 *   <li>大类变更按权限变更管理（MD-32）：列出受影响的厂家；有厂家会失去范围时不让提交；提交人要确认已核对；
 *       生效日期不早于公示期结束（参数 other.categoryChangeNoticeDays）。</li>
 *   <li>规格归一类的操作复核通过后生成待回补项、挂到回补批次，不立即回补历史（MD-42）。</li>
 * </ul>
 */
public class MasterChangeService {

    public static final String AUDIT_OBJECT = "MASTER_CHANGE";
    public static final String NO_PREFIX = "MDC-";

    private static final Logger log = LoggerFactory.getLogger(MasterChangeService.class);
    private static final DateTimeFormatter NO_DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final int MAX_IMPACT_ROWS = 300;
    private static final int NO_RETRIES = 5;

    private final JdbcMasterChangeStore store;
    private final ChangeJson json;
    private final ChangeOpExecutor executor;
    private final CategoryDirectory categories;
    private final MasterChangeAudience audience;
    private final Supplier<ParamReader> params;
    private final NormBackfillService backfill;
    private final MasterChangeNotifier notifier;
    private final TransactionTemplate bizTransaction;
    private final IdGenerator idGenerator;
    private final AuditLogger auditLogger;
    private final ChangeClock clock;

    public MasterChangeService(JdbcMasterChangeStore store, ChangeJson json, ChangeOpExecutor executor,
            CategoryDirectory categories, MasterChangeAudience audience, Supplier<ParamReader> params,
            NormBackfillService backfill, MasterChangeNotifier notifier, TransactionTemplate bizTransaction,
            IdGenerator idGenerator, AuditLogger auditLogger, ChangeClock clock) {
        this.store = store;
        this.json = json;
        this.executor = executor;
        this.categories = categories;
        this.audience = audience;
        this.params = params;
        this.backfill = backfill;
        this.notifier = notifier;
        this.bizTransaction = bizTransaction;
        this.idGenerator = idGenerator;
        this.auditLogger = auditLogger;
        this.clock = clock;
    }

    /**
     * 草稿的内容。
     *
     * @param categoryCode 所属大类的编码；不属于某一个大类的给 null
     * @param target       变更的对象，给人看的写法，例如“焊管 · 壁厚分段”
     * @param content      变更内容的摘要；不给时用各个操作的名称
     * @param ops          操作清单
     */
    public record DraftCommand(String categoryCode, String target, String content, List<ChangeOp> ops) {
    }

    /**
     * 提交时填的内容。
     *
     * @param reason          变更原因
     * @param effectiveDate   生效日期
     * @param recalcRequested 申请按新方案重算历史数据
     * @param impactAcked     我已核对权限影响评估（大类变更必须勾）
     */
    public record SubmitCommand(String reason, LocalDate effectiveDate, boolean recalcRequested,
                                boolean impactAcked) {
    }

    // ---------------------------------------------------------------- 查

    public MasterChange get(long changeId) {
        return store.find(changeId).orElseThrow(() -> new BizException(MasterChangeErrorCode.CHANGE_NOT_FOUND));
    }

    /** 列表，从新到旧；不带操作清单和影响评估。status 为 null 是全部。 */
    public KeysetPage<MasterChange> page(MasterChangeStatus status, String cursor, int pageSize) {
        return store.page(status, cursor, pageSize);
    }

    public List<ChangeOp> opsOf(MasterChange change) {
        return json.readOps(change.ops());
    }

    public MasterChangeImpact impactOf(MasterChange change) {
        return json.readImpact(change.impact());
    }

    // ---------------------------------------------------------------- 草稿

    /** [*] → 草稿：编辑并保存。 */
    public MasterChange create(DraftCommand command, ChangeActor actor) {
        checkDraft(command);
        LocalDateTime now = clock.now();
        String prefix = NO_PREFIX + now.toLocalDate().format(NO_DATE) + "-";
        for (int attempt = 0; attempt < NO_RETRIES; attempt++) {
            int seq = store.lastNoWithPrefix(prefix)
                    .map(last -> Integer.parseInt(last.substring(prefix.length())) + 1).orElse(1);
            MasterChange draft = draftOf(idGenerator.nextId(), prefix + String.format("%03d", seq), command, actor,
                    now);
            try {
                store.insertDraft(draft);
                return get(draft.changeId());
            } catch (DuplicateKeyException e) {
                log.debug("变更单号 {} 被别人先用了，换下一个", draft.changeNo());
            }
        }
        throw new BizException(MasterChangeErrorCode.STATE_CHANGED, "同时建变更单的人太多，请再试一次");
    }

    /** 草稿改内容。expectedRevision 是打开草稿时看到的修订号：别处改过就对不上。 */
    public MasterChange update(long changeId, int expectedRevision, DraftCommand command, ChangeActor actor) {
        MasterChange current = owned(changeId, actor);
        requireStatus(current, MasterChangeStatus.DRAFT);
        checkDraft(command);
        MasterChange draft = draftOf(changeId, current.changeNo(), command, actor, current.createdAt());
        if (!store.updateDraft(draft, expectedRevision, clock.now())) {
            throw new BizException(MasterChangeErrorCode.STATE_CHANGED);
        }
        return get(changeId);
    }

    /** 草稿 → [*]：放弃。 */
    public void discard(long changeId, ChangeActor actor) {
        MasterChange current = owned(changeId, actor);
        MasterChangeTransition.DISCARD.require(current.status());
        if (!store.deleteDraft(changeId, actor.userId())) {
            throw new BizException(MasterChangeErrorCode.STATE_CHANGED);
        }
    }

    // ---------------------------------------------------------------- 影响评估

    /** 草稿 → 影响评估：按现在的主数据试做一遍，生成影响评估。有操作不合规则时报错，状态不变。 */
    public MasterChange assess(long changeId, ChangeActor actor) {
        MasterChange current = owned(changeId, actor);
        MasterChangeTransition.ASSESS.require(current.status());
        MasterChangeImpact impact = evaluate(current).impact();
        if (!store.assess(changeId, current.revision(), actor.userId(), json.writeImpact(impact), clock.now())) {
            throw new BizException(MasterChangeErrorCode.STATE_CHANGED);
        }
        return get(changeId);
    }

    /** 影响评估 → 草稿：返回修改。 */
    public MasterChange backToEdit(long changeId, ChangeActor actor) {
        MasterChange current = owned(changeId, actor);
        MasterChangeTransition.BACK_TO_EDIT.require(current.status());
        return toDraft(current, actor);
    }

    /** 已驳回、已撤回 → 草稿：修改后重新提交。 */
    public MasterChange reopen(long changeId, ChangeActor actor) {
        MasterChange current = owned(changeId, actor);
        if (current.status() != MasterChangeStatus.WITHDRAWN) {
            MasterChangeTransition.REOPEN_REJECTED.require(current.status());
        }
        return toDraft(current, actor);
    }

    // ---------------------------------------------------------------- 提交、复核

    /** 影响评估 → 待复核：填写原因和生效日期后提交。 */
    public MasterChange submit(long changeId, SubmitCommand command, ChangeActor actor) {
        MasterChange current = owned(changeId, actor);
        MasterChangeTransition.SUBMIT.require(current.status());
        LocalDateTime now = clock.now();
        if (command.reason() == null || command.reason().isBlank() || command.reason().length() > 500) {
            throw new BizException(MasterChangeErrorCode.CHANGE_INVALID,
                    MasterChangeErrorCode.CHANGE_INVALID.message() + "：变更原因必填，不超过 500 个字");
        }
        if (command.effectiveDate() == null || command.effectiveDate().isBefore(now.toLocalDate())) {
            throw new BizException(MasterChangeErrorCode.EFFECTIVE_DATE_INVALID,
                    MasterChangeErrorCode.EFFECTIVE_DATE_INVALID.message() + "：必填，不能早于今天");
        }
        // 评估以后主数据可能又变了：提交时重新评估，存下来的是提交这一刻的
        Evaluation evaluation = evaluate(current, command.effectiveDate());
        MasterChangeImpact impact = evaluation.impact();
        Integer noticeDays = null;
        if (impact.permission() != null) {
            if (!impact.permission().losses().isEmpty()) {
                throw new BizException(MasterChangeErrorCode.SCOPE_LOSS,
                        MasterChangeErrorCode.SCOPE_LOSS.message() + "：" + impact.permission().losses().get(0));
            }
            if (!command.impactAcked()) {
                throw new BizException(MasterChangeErrorCode.IMPACT_NOT_ACKED);
            }
            noticeDays = impact.permission().noticeDays();
            requireNoticePeriod(command.effectiveDate(), now.toLocalDate(), noticeDays);
        }
        if (command.recalcRequested() && impact.history().treatment() != HistoryTreatment.RECALC_ON_REQUEST) {
            throw new BizException(MasterChangeErrorCode.RECALC_NOT_APPLICABLE);
        }
        Integer days = noticeDays;
        AuditEvent event = AuditEvent.of(AuditAction.MASTER_DATA_CHANGE).object(AUDIT_OBJECT, changeId)
                .summary("提交主数据变更：" + current.target()).reason(command.reason()).refNo(current.changeNo())
                .after(AuditValues.builder().put("status", MasterChangeStatus.IN_REVIEW)
                        .put("effectiveDate", command.effectiveDate()).put("content", current.content()).build())
                .build();
        auditLogger.run(event, operation -> bizTransaction.executeWithoutResult(tx -> {
            if (!store.submit(changeId, current.revision(), actor.userId(), json.writeImpact(impact),
                    command.reason().strip(), command.effectiveDate(), command.recalcRequested(),
                    command.impactAcked(), days, now)) {
                throw new BizException(MasterChangeErrorCode.STATE_CHANGED);
            }
            notifier.pendingReview(current);
        }));
        return get(changeId);
    }

    /** 待复核 → 待生效：另一人复核通过。规格归一类的操作在这里生成待回补项。 */
    public MasterChange approve(long changeId, String comment, ChangeActor reviewer) {
        MasterChange current = get(changeId);
        MasterChangeTransition.APPROVE.require(current.status());
        requireOtherPerson(current, reviewer);
        LocalDateTime now = clock.now();
        if (current.permissionChange()) {
            // 公示期从复核通过、发出通知算起：离生效日期不够了只能驳回，由提交人改生效日期
            requireNoticePeriod(current.effectiveDate(), now.toLocalDate(),
                    current.noticeDays() == null ? 0 : current.noticeDays());
        }
        // 提交以后主数据可能又变了：通过以前再试做一遍，过不了的不能进待生效
        Evaluation evaluation = evaluate(current);
        if (evaluation.impact().permission() != null && !evaluation.impact().permission().losses().isEmpty()) {
            throw new BizException(MasterChangeErrorCode.SCOPE_LOSS, MasterChangeErrorCode.SCOPE_LOSS.message()
                    + "：" + evaluation.impact().permission().losses().get(0));
        }
        List<ChangeOp> ops = opsOf(current);
        int notice = notifier.hasReviewedNotices(current, ops) ? MasterChange.NOTICE_REVIEWED : 0;
        AuditEvent event = AuditEvent.of(AuditAction.MASTER_DATA_CHANGE).object(AUDIT_OBJECT, changeId)
                .summary("复核通过主数据变更：" + current.target()).reason(comment).refNo(current.changeNo())
                .before(AuditValues.builder().put("status", current.status()).build())
                .after(AuditValues.builder().put("status", MasterChangeStatus.PENDING_EFFECTIVE)
                        .put("effectiveDate", current.effectiveDate()).build())
                .build();
        auditLogger.run(event, operation -> bizTransaction.executeWithoutResult(tx -> {
            if (!store.review(changeId, MasterChangeStatus.PENDING_EFFECTIVE, reviewer.userId(), reviewer.name(),
                    comment, notice, now)) {
                throw new BizException(MasterChangeErrorCode.STATE_CHANGED);
            }
            backfill.attach(get(changeId), evaluation.impact().backfill());
        }));
        dispatchQuietly(changeId);
        return get(changeId);
    }

    /** 待复核 → 已驳回：复核驳回，要写意见。 */
    public MasterChange reject(long changeId, String comment, ChangeActor reviewer) {
        MasterChange current = get(changeId);
        MasterChangeTransition.REJECT.require(current.status());
        requireOtherPerson(current, reviewer);
        if (comment == null || comment.isBlank() || comment.length() > 500) {
            throw new BizException(MasterChangeErrorCode.CHANGE_INVALID,
                    MasterChangeErrorCode.CHANGE_INVALID.message() + "：驳回要写意见，不超过 500 个字");
        }
        AuditEvent event = AuditEvent.of(AuditAction.MASTER_DATA_CHANGE).object(AUDIT_OBJECT, changeId)
                .summary("驳回主数据变更：" + current.target()).reason(comment).refNo(current.changeNo())
                .before(AuditValues.builder().put("status", current.status()).build())
                .after(AuditValues.builder().put("status", MasterChangeStatus.REJECTED).build()).build();
        auditLogger.run(event, operation -> bizTransaction.executeWithoutResult(tx -> {
            if (!store.review(changeId, MasterChangeStatus.REJECTED, reviewer.userId(), reviewer.name(),
                    comment.strip(), 0, clock.now())) {
                throw new BizException(MasterChangeErrorCode.STATE_CHANGED);
            }
        }));
        return get(changeId);
    }

    /** 待复核 → 已撤回：提交人撤回。 */
    public MasterChange withdraw(long changeId, ChangeActor actor) {
        MasterChange current = owned(changeId, actor);
        MasterChangeTransition.WITHDRAW.require(current.status());
        AuditEvent event = AuditEvent.of(AuditAction.MASTER_DATA_CHANGE).object(AUDIT_OBJECT, changeId)
                .summary("撤回主数据变更：" + current.target()).refNo(current.changeNo())
                .before(AuditValues.builder().put("status", current.status()).build())
                .after(AuditValues.builder().put("status", MasterChangeStatus.WITHDRAWN).build()).build();
        auditLogger.run(event, operation -> bizTransaction.executeWithoutResult(tx -> {
            if (!store.withdraw(changeId, actor.userId(), clock.now())) {
                throw new BizException(MasterChangeErrorCode.STATE_CHANGED);
            }
        }));
        return get(changeId);
    }

    // ---------------------------------------------------------------- 试做和影响评估

    /** 一次评估的结果。 */
    record Evaluation(MasterChangeImpact impact, List<OpResult> results) {
    }

    /** 按现在的主数据把整张单试做一遍（做完回滚），得出影响评估。 */
    Evaluation evaluate(MasterChange change) {
        return evaluate(change, change.effectiveDate());
    }

    /**
     * @param effectiveDate 生效日期；还没有（草稿做影响评估）时为 null，试做按当天
     */
    Evaluation evaluate(MasterChange change, LocalDate effectiveDate) {
        List<ChangeOp> ops = opsOf(change);
        Permission permission = PermissionImpactRules.isPermissionChange(ops) ? permissionOf(ops) : null;
        OpContext context = new OpContext(change.changeNo(), change.submitterId(), change.submitterName(),
                change.reason(), null, null, effectiveDate == null ? clock.now().toLocalDate() : effectiveDate);
        List<OpResult> results = bizTransaction.execute(tx -> {
            tx.setRollbackOnly();
            return executor.execute(ops, context, true);
        });
        return new Evaluation(impactOf(ops, results, permission), results);
    }

    private MasterChangeImpact impactOf(List<ChangeOp> ops, List<OpResult> results, Permission permission) {
        List<Row> rows = new ArrayList<>();
        List<BackfillPreview> previews = new ArrayList<>();
        Set<DictType> dicts = EnumSet.noneOf(DictType.class);
        Set<HistoryTreatment> treatments = EnumSet.noneOf(HistoryTreatment.class);
        for (OpResult result : results) {
            Set<String> names = new LinkedHashSet<>(result.before().keySet());
            names.addAll(result.after().keySet());
            if (names.isEmpty()) {
                rows.add(new Row(result.summary(), "", "", result.kind().label()));
            }
            for (String name : names) {
                rows.add(new Row(result.summary() + " · " + name, result.before().getOrDefault(name, ""),
                        result.after().getOrDefault(name, ""), result.kind().label()));
            }
            dicts.addAll(result.kind().dicts());
            treatments.add(result.history());
            if (result.backfill() != null) {
                OpResult.Backfill facts = result.backfill();
                previews.add(new BackfillPreview(result.index(), facts.changeType(), facts.productId(),
                        facts.productName(), facts.changeText(), facts.targetSpec()));
            }
        }
        List<String> warnings = new ArrayList<>();
        if (rows.size() > MAX_IMPACT_ROWS) {
            warnings.add("评估项太多，只列出前 " + MAX_IMPACT_ROWS + " 项");
            rows = rows.subList(0, MAX_IMPACT_ROWS);
        }
        HistoryTreatment overall = HistoryRules.overall(treatments);
        String detail = new TreeSet<>(treatments).stream().filter(treatment -> treatment != HistoryTreatment.NONE)
                .map(HistoryRules::describe).collect(Collectors.joining("；"));
        if (!previews.isEmpty()) {
            warnings.add("有 " + previews.size() + " 项规格归一类的变更：复核通过后进入归一回补批次，历史数据不立即回补");
        }
        if (permission != null) {
            warnings.add("这是大类变更，按权限变更管理：生效日期要留出 " + permission.noticeDays() + " 天公示期");
            warnings.addAll(permission.losses());
        }
        String dictNames = dicts.stream().map(DictType::label).collect(Collectors.joining("、"));
        boolean bands = ops.stream().anyMatch(op -> op.kind() == ChangeOpKind.BAND_PUBLISH);
        return new MasterChangeImpact(rows,
                new History(overall, detail.isEmpty() ? HistoryRules.describe(HistoryTreatment.NONE) : detail),
                "生效后下游 ERP 通过字典接口取到新版本的" + dictNames,
                "生效后" + dictNames + "的版本号各加一，旧版本号留在版本记录里"
                        + (bands ? "；分段字典生成新版本，旧版本保留" : ""),
                warnings, permission, previews);
    }

    /** 大类变更的权限影响评估：按评估时的品类树和厂家资格算。 */
    private Permission permissionOf(List<ChangeOp> ops) {
        Map<Long, String> codeById = new LinkedHashMap<>();
        Map<Long, ProductAt> products = new LinkedHashMap<>();
        for (CategoryNode node : categories.tree().categories()) {
            codeById.put(node.category().categoryId(), node.category().code());
            for (ProductNode product : node.products()) {
                products.put(product.product().productId(), new ProductAt(product.product().productId(),
                        product.product().name(), node.category().code()));
            }
        }
        Shape shape = new Shape(codeById, products);
        Plan plan = PermissionImpactRules.plan(shape, ops);
        Set<String> existing = plan.existingCodes(shape);
        List<QualifiedMill> mills = existing.isEmpty() ? List.of() : audience.millsQualifiedFor(existing);
        List<MillScope> scopes = PermissionImpactRules.migrate(shape, plan, mills);
        int[] downstream = {0};
        if (!existing.isEmpty()) {
            audience.forEachDownstreamDeclaring(existing, 500, batch -> downstream[0] += batch.size());
        }
        List<String> losses = scopes.stream().filter(MillScope::loss)
                .map(scope -> scope.name() + "：" + scope.note()).toList();
        int noticeDays = params.get().snapshot().intValue(PlatformParams.OTHER_CATEGORY_CHANGE_NOTICE_DAYS);
        Set<String> all = new TreeSet<>(plan.affectedCodes(shape));
        all.addAll(plan.created());
        String summary = "涉及大类 " + String.join("、", all) + "；" + scopes.size() + " 家厂家的范围有变化，其中 "
                + losses.size() + " 家会失去范围；" + downstream[0] + " 家下游企业要确认经营大类申报";
        return new Permission(
                List.of(new AffectedObject("厂家", scopes.size(), "家", "按自产品名迁移资格大类，范围随之变化"),
                        new AffectedObject("下游企业", downstream[0], "家", "生效前确认经营大类申报")),
                scopes, summary, losses, List.copyOf(existing), noticeDays, clock.today().plusDays(noticeDays));
    }

    // ---------------------------------------------------------------- 小工具

    private void checkDraft(DraftCommand command) {
        if (command.target() == null || command.target().isBlank() || command.target().length() > 128) {
            throw invalid("变更的对象必填，不超过 128 个字");
        }
        if (command.content() != null && command.content().length() > 500) {
            throw invalid("变更内容的摘要不超过 500 个字");
        }
        if (command.categoryCode() != null && !command.categoryCode().matches("[A-Z0-9_]{1,32}")) {
            throw invalid("所属大类的编码不对");
        }
        json.validate(command.ops());
    }

    private MasterChange draftOf(long changeId, String changeNo, DraftCommand command, ChangeActor actor,
            LocalDateTime createdAt) {
        List<ChangeOp> ops = command.ops();
        String content = command.content() == null || command.content().isBlank()
                ? ops.stream().map(op -> op.kind().label()).distinct().collect(Collectors.joining("、"))
                : command.content().strip();
        if (content.length() > 500) {
            content = content.substring(0, 499) + "…";
        }
        return new MasterChange(changeId, changeNo, ops.get(0).kind().object(), command.categoryCode(),
                command.target().strip(), content, json.writeOps(ops), ops.size(),
                PermissionImpactRules.isPermissionChange(ops), MasterChangeStatus.DRAFT, 1, null, null, null, null,
                false, false, null, actor.userId(), actor.name(), null, null, null, null, null, null, null, 0, 0,
                null, null, createdAt, createdAt);
    }

    private MasterChange toDraft(MasterChange current, ChangeActor actor) {
        if (!store.backToDraft(current.changeId(), current.status(), actor.userId(), clock.now())) {
            throw new BizException(MasterChangeErrorCode.STATE_CHANGED);
        }
        return get(current.changeId());
    }

    private MasterChange owned(long changeId, ChangeActor actor) {
        MasterChange current = get(changeId);
        if (current.submitterId() != actor.userId()) {
            throw new BizException(MasterChangeErrorCode.NOT_SUBMITTER);
        }
        return current;
    }

    private static void requireStatus(MasterChange current, MasterChangeStatus expected) {
        if (current.status() != expected) {
            throw new BizException(MasterChangeErrorCode.STATUS_INVALID,
                    MasterChangeErrorCode.STATUS_INVALID.message() + "：现在是“" + current.status().label() + "”");
        }
    }

    private static void requireOtherPerson(MasterChange current, ChangeActor reviewer) {
        if (current.submitterId() == reviewer.userId()) {
            throw new BizException(MasterChangeErrorCode.SELF_REVIEW);
        }
    }

    private static void requireNoticePeriod(LocalDate effectiveDate, LocalDate today, int noticeDays) {
        if (effectiveDate.isBefore(today.plusDays(noticeDays))) {
            throw new BizException(MasterChangeErrorCode.NOTICE_PERIOD, MasterChangeErrorCode.NOTICE_PERIOD.message()
                    + "：大类变更的生效日期最早是 " + today.plusDays(noticeDays));
        }
    }

    private void dispatchQuietly(long changeId) {
        try {
            notifier.dispatch(changeId);
        } catch (RuntimeException e) {
            log.error("主数据变更 {} 复核通过后的通知没有发完，生效任务下一轮再发", changeId, e);
        }
    }

    private static BizException invalid(String detail) {
        return new BizException(MasterChangeErrorCode.CHANGE_INVALID,
                MasterChangeErrorCode.CHANGE_INVALID.message() + "：" + detail);
    }
}
