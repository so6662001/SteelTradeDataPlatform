package com.sdp.enterprise.scope;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.enterprise.EnterpriseText;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.qualification.ApplicationCategory;
import com.sdp.enterprise.qualification.MillQualification;
import com.sdp.enterprise.qualification.QualificationApplication;
import com.sdp.enterprise.qualification.QualificationCategoryLookup;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.ProductOption;
import com.sdp.enterprise.qualification.QualificationChangeApplications;
import com.sdp.enterprise.qualification.QualificationChangeApplications.CheckedChange;
import com.sdp.enterprise.qualification.QualificationErrorCode;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredCategory;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredMaterial;
import com.sdp.enterprise.qualification.RegisteredCategory;
import com.sdp.enterprise.qualification.persistence.biz.JdbcQualificationStore;
import com.sdp.enterprise.scope.ScopeChangeViews.AddCategory;
import com.sdp.enterprise.scope.ScopeChangeViews.AddMaterial;
import com.sdp.enterprise.scope.ScopeChangeViews.CategoryView;
import com.sdp.enterprise.scope.ScopeChangeViews.ChangeDetail;
import com.sdp.enterprise.scope.ScopeChangeViews.ChangeView;
import com.sdp.enterprise.scope.ScopeChangeViews.ImpactPreview;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeChangeStore;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeChangeStore.Filter;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeChangeStore.OpenCategory;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 可见范围变更单（SM-02、FL-15）：厂家增加、减少资格大类，运营发起减少、复核、撤回。
 *
 * <p>可见范围不存表，是资格大类的并集；所以“变更可见范围”只有一条路：变更单办到“已执行”，由
 * {@link ScopeChangeExecutor} 改登记的资格大类。这里只管变更单到“待生效”为止的每一步。
 *
 * <ul>
 *   <li>每一步先过 {@link ScopeChangeStateMachine}（谁、从什么状态），再过 {@link ScopeChangeRules}（别的条件），
 *       然后带条件更新变更单（只有一个改得动），并发时没改到报 3912。</li>
 *   <li>每个改动都留痕（{@link AuditAction#VISIBLE_SCOPE_CHANGE}）：业务事务包在留痕里面，留痕写不进去业务也不落库。
 *       运营动某家厂家的变更单，填被操作的企业。</li>
 *   <li>同一家企业的同一个大类同时只有一张没有办完的变更单：靠变更单大类表上的唯一键保证，撞上了报 3916。</li>
 * </ul>
 *
 * <p>这一版只做增加和减少两种。SM-02 里“开始 → 待复核”的另外四种来源（资格到期、撤销、集团关联变化、品类树调整）
 * 现在各自直接生效（到期和撤销改资格的状态，集团归并改成员关系），不生成变更单。
 */
public class ScopeChangeService {

    /** 留痕里的对象类型。 */
    public static final String OBJECT = "SCOPE_CHANGE";
    public static final int MAX_PAGE_SIZE = 100;

    static final int MINE_LIMIT = 50;
    static final int RECORD_LIMIT = 200;

    private final JdbcScopeChangeStore changes;
    private final JdbcQualificationStore qualifications;
    private final QualificationChangeApplications changeApplications;
    private final QualificationCategoryLookup categories;
    private final BuyerQueries buyers;
    private final ScopeImpactLookup impacts;
    private final ScopeChangeNotifier notifier;
    private final ScopeChangeExecutor executor;
    private final IdGenerator ids;
    private final AuditLogger auditLogger;
    private final TransactionOperations bizTransaction;
    private final Clock clock;

    public ScopeChangeService(JdbcScopeChangeStore changes, JdbcQualificationStore qualifications,
            QualificationChangeApplications changeApplications, QualificationCategoryLookup categories,
            BuyerQueries buyers, ScopeImpactLookup impacts, ScopeChangeNotifier notifier,
            ScopeChangeExecutor executor, IdGenerator ids, AuditLogger auditLogger,
            TransactionOperations bizTransaction, Clock clock) {
        this.changes = changes;
        this.qualifications = qualifications;
        this.changeApplications = changeApplications;
        this.categories = categories;
        this.buyers = buyers;
        this.impacts = impacts;
        this.notifier = notifier;
        this.executor = executor;
        this.ids = ids;
        this.auditLogger = auditLogger;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 厂家

    /** 登录的人所在企业的变更单，新的在前，最多 {@link #MINE_LIMIT} 张。 */
    public List<ChangeView> mine() {
        CurrentUser user = Permissions.require(Feature.UP_QUALIFICATION, AccessLevel.READ);
        boolean canOperate = Permissions.has(Feature.UP_QUALIFICATION, AccessLevel.OPERATE);
        return views(changes.listOfEnterprise(user.enterpriseId(), MINE_LIMIT),
                change -> false,
                change -> canOperate && change.status() == ScopeChangeStatus.PENDING_REVIEW
                        && change.origin() == ScopeChangeOrigin.MILL);
    }

    /**
     * 厂家减少资格大类之前看受影响的内容（UP-117）。只算不存。
     *
     * @throws BizException 见 {@link #submitReduce}，除了 3915
     */
    public ImpactPreview previewReduce(List<String> categoryCodes) {
        CurrentUser user = Permissions.require(Feature.UP_QUALIFICATION, AccessLevel.OPERATE);
        return preview(user.enterpriseId(), categoryCodes);
    }

    /**
     * 厂家提交减少资格大类（SM-02“开始 → 待复核”）。生效日由运营复核时定。
     *
     * @throws BizException 3918 没有厂家资格；3923 资格现在不是有效的；3913 选的不是现在有效的资格大类；
     *                      3914 减完一个不剩；3915 没有确认受影响的内容；3916 其中有大类已经有一张没有办完的变更单
     */
    public ChangeView submitReduce(List<String> categoryCodes, String reason, boolean impactConfirmed) {
        CurrentUser user = Permissions.require(Feature.UP_QUALIFICATION, AccessLevel.OPERATE);
        ScopeChangeStatus target = ScopeChangeStateMachine.target(null, ScopeChangeTransition.INITIATE,
                ScopeChangeActor.ENTERPRISE_ADMIN);
        return reduce(user, ScopeChangeOrigin.MILL, ScopeChangeActor.ENTERPRISE_ADMIN, target, user.enterpriseId(),
                categoryCodes, EnterpriseText.optional(reason), null, impactConfirmed);
    }

    /**
     * 厂家申请增加资格大类（SM-02“开始 → 待资格审核”）：同一个事务里生成一份“资格变更”的资格申请，
     * 由运营在厂家资格审核里初审、复核。
     *
     * @throws BizException 3918 没有厂家资格；3923 资格现在不是有效的；3760 没有勾选承诺；3917 要增加的大类已经登记着；
     *                      3916 已经有一张没有办完的变更单；大类、品名、材料不对见
     *                      {@link QualificationChangeApplications#check}
     */
    public ChangeView submitAdd(List<AddCategory> wanted, List<AddMaterial> materials, String reason,
            boolean committed) {
        CurrentUser user = Permissions.require(Feature.UP_QUALIFICATION, AccessLevel.OPERATE);
        ScopeChangeStatus target = ScopeChangeStateMachine.target(null, ScopeChangeTransition.APPLY_ADD,
                ScopeChangeActor.ENTERPRISE_ADMIN);
        long enterpriseId = user.enterpriseId();
        LocalDate today = today();
        MillQualification qualification = effectiveQualification(enterpriseId, today);
        if (!committed) {
            throw new BizException(QualificationErrorCode.QUALIFICATION_COMMITMENT_REQUIRED);
        }
        String why = EnterpriseText.optional(reason);
        CheckedChange checked = changeApplications.check(enterpriseId,
                clean(wanted).stream().map(item -> new DeclaredCategory(item.categoryCode(), item.productIds()))
                        .toList(),
                clean(materials).stream()
                        .map(item -> new DeclaredMaterial(item.materialId(), item.itemId(), item.categoryCode()))
                        .toList());
        Set<String> codes = checked.categories().stream().map(ApplicationCategory::categoryCode)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> registered = qualifications.categoriesOf(qualification.qualificationId()).stream()
                .filter(RegisteredCategory::active).map(RegisteredCategory::categoryCode)
                .collect(Collectors.toSet());
        ScopeChangeRules.requireAddable(codes, registered, openCodes(enterpriseId).keySet());
        Buyer buyer = buyerOf(enterpriseId);

        long changeId = ids.nextId();
        AuditEvent event = AuditEvent.of(AuditAction.VISIBLE_SCOPE_CHANGE).object(OBJECT, changeId)
                .summary("可见范围变更：申请增加资格大类").reason(why).build();
        AtomicReference<ScopeChange> saved = new AtomicReference<>();
        auditLogger.run(event, op -> bizTransaction.executeWithoutResult(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            QualificationApplication application = changeApplications.create(qualification, checked, user, now);
            ScopeChange created = new ScopeChange(changeId, ScopeChangeRules.changeNo(changeId, today),
                    buyer.buyerId(), buyer.name(), enterpriseId, qualification.enterpriseName(),
                    qualification.qualificationId(), ScopeChangeType.ADD, ScopeChangeOrigin.MILL, target, 1, why,
                    null, false, application.applicationId(), application.applicationNo(), user.userId(),
                    nameOf(user), now, null, null, null, null, null);
            insert(created, checked.categories().stream()
                    .map(category -> new ScopeChangeCategory(changeId, category.categoryCode(), enterpriseId,
                            category.steel(), category.declaredProductIds(), ScopeImpact.UNKNOWN))
                    .toList(), now);
            record(created, ScopeChangeAction.SUBMIT, ScopeChangeActor.ENTERPRISE_ADMIN, user, why, now);
            op.after(AuditValues.builder().put("变更单状态", target).put("类型", ScopeChangeType.ADD)
                    .putCodes("资格品类", codes).put("资格申请", application.applicationNo()).build());
            saved.set(created);
        }));
        return view(saved.get(), change -> false, change -> false);
    }

    /**
     * 厂家在复核以前撤回本企业发起的变更单（SM-02“待复核 → 已撤回”）。
     *
     * @throws BizException 3910 没有这张变更单，或者不是本企业的；3919 不是本企业发起的；3911 不在待复核；3912 并发时没改到
     */
    public ChangeView withdrawByMill(long changeId) {
        CurrentUser user = Permissions.require(Feature.UP_QUALIFICATION, AccessLevel.OPERATE);
        ScopeChange change = changes.find(changeId)
                .filter(found -> user.enterpriseId() != null && found.enterpriseId() == user.enterpriseId())
                .orElseThrow(() -> new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_NOT_FOUND));
        return view(withdraw(change, user, ScopeChangeActor.ENTERPRISE_ADMIN, true), found -> false, found -> false);
    }

    // ------------------------------------------------------------------ 运营

    /**
     * 变更单的一页，新的在前。
     *
     * @param keyword  购买主体或企业名称里含这几个字；不限传 null
     * @param pageSize 1 到 {@link #MAX_PAGE_SIZE}
     */
    public KeysetPage<ChangeView> page(ScopeChangeType type, ScopeChangeStatus status, String keyword, String cursor,
            int pageSize) {
        CurrentUser user = Permissions.require(Feature.OP_VISIBLE_SCOPE, AccessLevel.READ);
        requirePageSize(pageSize);
        long beforeId = cursor == null || cursor.isBlank() ? Long.MAX_VALUE
                : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
        String word = keyword == null || keyword.isBlank() ? null : keyword.trim();
        List<ScopeChange> rows = changes.page(new Filter(type, status, word), beforeId, pageSize + 1);
        boolean more = rows.size() > pageSize;
        List<ScopeChange> shown = more ? rows.subList(0, pageSize) : rows;
        boolean canOperate = Permissions.has(Feature.OP_VISIBLE_SCOPE, AccessLevel.OPERATE);
        return new KeysetPage<>(views(shown, change -> canOperate && reviewableBy(change, user),
                change -> canOperate && withdrawableBy(change, user)),
                more ? KeysetCursor.encode(List.of(shown.get(pageSize - 1).changeId())) : null);
    }

    /** 一张变更单连同它的操作记录。没有这张报 3910。 */
    public ChangeDetail detail(long changeId) {
        CurrentUser user = Permissions.require(Feature.OP_VISIBLE_SCOPE, AccessLevel.READ);
        ScopeChange change = changes.find(changeId)
                .orElseThrow(() -> new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_NOT_FOUND));
        boolean canOperate = Permissions.has(Feature.OP_VISIBLE_SCOPE, AccessLevel.OPERATE);
        List<ScopeChangeRecord> records = new ArrayList<>(changes.recordsOf(changeId, RECORD_LIMIT));
        Collections.reverse(records);
        return new ChangeDetail(view(change, found -> canOperate && reviewableBy(found, user),
                found -> canOperate && withdrawableBy(found, user)), records);
    }

    /** 运营发起减少之前，按选的企业和大类看受影响的内容（OP-26）。只算不存。 */
    public ImpactPreview previewReduceFor(long enterpriseId, List<String> categoryCodes) {
        Permissions.require(Feature.OP_VISIBLE_SCOPE, AccessLevel.OPERATE);
        return preview(enterpriseId, categoryCodes);
    }

    /**
     * 运营发起减少一家厂家的资格大类（SM-02“开始 → 待复核”）。要另一个人复核。
     *
     * @throws BizException 3924 没有写原因；3920 没有填生效日期或者早于今天；其余同 {@link #submitReduce}
     */
    public ChangeView initiateReduce(long enterpriseId, List<String> categoryCodes, String reason,
            LocalDate effectiveDate, boolean impactConfirmed) {
        CurrentUser user = Permissions.require(Feature.OP_VISIBLE_SCOPE, AccessLevel.OPERATE);
        ScopeChangeStatus target = ScopeChangeStateMachine.target(null, ScopeChangeTransition.INITIATE,
                ScopeChangeActor.OPERATOR);
        String why = ScopeChangeRules.requireReason(reason);
        LocalDate effective = ScopeChangeRules.effectiveOnSubmit(effectiveDate, today(), true);
        return reduce(user, ScopeChangeOrigin.OPERATOR, ScopeChangeActor.OPERATOR, target, enterpriseId,
                categoryCodes, why, effective, impactConfirmed);
    }

    /**
     * 复核（SM-02“待复核 → 待生效”或“待复核 → 已驳回”）。通过时生效日已经到了的当场执行。
     *
     * @param effectiveDate 通过时定的生效日；不给用发起时填的，增加的变更单都没有时是当天
     * @param note          驳回的原因（必填），或者通过时的说明
     * @throws BizException 3910 没有这张；3911 不在待复核；3921 复核人就是发起人；3920 生效日定不下来或者早于今天；
     *                      3922 驳回没有写原因；3912 并发时没改到
     */
    public ChangeView review(long changeId, boolean approve, LocalDate effectiveDate, String note) {
        CurrentUser user = Permissions.require(Feature.OP_VISIBLE_SCOPE, AccessLevel.OPERATE);
        ScopeChange change = changes.find(changeId)
                .orElseThrow(() -> new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_NOT_FOUND));
        ScopeChangeTransition transition = approve ? ScopeChangeTransition.REVIEW_APPROVE
                : ScopeChangeTransition.REVIEW_REJECT;
        ScopeChangeStatus target = ScopeChangeStateMachine.target(change.status(), transition,
                ScopeChangeActor.OPERATOR);
        ScopeChangeRules.requireAnotherReviewer(change, user.userId());
        String remark = approve ? EnterpriseText.optional(note) : ScopeChangeRules.requireRejectReason(note);
        LocalDate effective = approve ? ScopeChangeRules.effectiveOnApprove(change.type(), effectiveDate,
                change.effectiveDate(), today()) : change.effectiveDate();

        AuditEvent event = AuditEvent.of(AuditAction.VISIBLE_SCOPE_CHANGE).object(OBJECT, changeId)
                .targetEnterprise(change.enterpriseId())
                .summary("可见范围变更：" + (approve ? "复核通过" : "复核驳回") + "（" + change.type().label() + "）")
                .reason(remark).build();
        AtomicReference<ScopeChange> saved = new AtomicReference<>();
        auditLogger.run(event, op -> bizTransaction.executeWithoutResult(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            ScopeChange after = change.reviewed(target, effective, user.userId(), nameOf(user), now, remark);
            if (!changes.update(change, after, now)) {
                throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_STATUS_CONFLICT);
            }
            if (approve) {
                notifier.reviewed(after);
            } else {
                changes.closeCategories(changeId, now);
            }
            record(after, approve ? ScopeChangeAction.REVIEW_APPROVE : ScopeChangeAction.REVIEW_REJECT,
                    ScopeChangeActor.OPERATOR, user, approve && remark == null ? "生效日 " + effective : remark, now);
            op.before(AuditValues.builder().put("变更单状态", change.status()).build());
            AuditValues.Builder values = AuditValues.builder().put("变更单状态", target);
            if (approve) {
                values.put("生效日", effective);
            }
            op.after(values.build());
            saved.set(after);
        }));
        if (approve && !effective.isAfter(today())) {
            executor.executeIfDue(changeId);
        }
        ScopeChange latest = changes.find(changeId).orElse(saved.get());
        return view(latest, found -> false, found -> false);
    }

    /**
     * 运营在复核以前撤回自己发起的变更单（SM-02“待复核 → 已撤回”）。
     *
     * @throws BizException 3910 没有这张；3919 不是自己发起的（厂家发起的由厂家撤回）；3911 不在待复核；3912 并发时没改到
     */
    public ChangeView withdrawByOperator(long changeId) {
        CurrentUser user = Permissions.require(Feature.OP_VISIBLE_SCOPE, AccessLevel.OPERATE);
        ScopeChange change = changes.find(changeId)
                .orElseThrow(() -> new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_NOT_FOUND));
        return view(withdraw(change, user, ScopeChangeActor.OPERATOR, false), found -> false, found -> false);
    }

    /** 全部变更单的操作记录，新的在前。 */
    public KeysetPage<ScopeChangeRecord> records(String cursor, int pageSize) {
        Permissions.require(Feature.OP_VISIBLE_SCOPE, AccessLevel.READ);
        requirePageSize(pageSize);
        long beforeId = cursor == null || cursor.isBlank() ? Long.MAX_VALUE
                : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
        List<ScopeChangeRecord> rows = changes.pageRecords(beforeId, pageSize + 1);
        boolean more = rows.size() > pageSize;
        List<ScopeChangeRecord> shown = more ? rows.subList(0, pageSize) : rows;
        return new KeysetPage<>(shown, more ? KeysetCursor.encode(List.of(shown.get(pageSize - 1).recordId())) : null);
    }

    // ------------------------------------------------------------------ 里面用的

    private ImpactPreview preview(long enterpriseId, List<String> categoryCodes) {
        LocalDate today = today();
        MillQualification qualification = effectiveQualification(enterpriseId, today);
        List<RegisteredCategory> chosen = reducible(qualification, categoryCodes, today);
        Buyer buyer = buyerOf(enterpriseId);
        List<ScopeChangeCategory> rows = withImpact(0, buyer.buyerId(), enterpriseId, chosen);
        List<CategoryView> shown = categoryViews(rows, true);
        return new ImpactPreview(shown, ScopeImpact.sum(rows.stream().map(ScopeChangeCategory::impact).toList()));
    }

    private ChangeView reduce(CurrentUser user, ScopeChangeOrigin origin, ScopeChangeActor actor,
            ScopeChangeStatus target, long enterpriseId, List<String> categoryCodes, String reason,
            LocalDate effectiveDate, boolean impactConfirmed) {
        LocalDate today = today();
        MillQualification qualification = effectiveQualification(enterpriseId, today);
        List<RegisteredCategory> chosen = reducible(qualification, categoryCodes, today);
        ScopeChangeRules.requireImpactConfirmed(impactConfirmed);
        Buyer buyer = buyerOf(enterpriseId);

        long changeId = ids.nextId();
        List<ScopeChangeCategory> rows = withImpact(changeId, buyer.buyerId(), enterpriseId, chosen);
        ScopeImpact total = ScopeImpact.sum(rows.stream().map(ScopeChangeCategory::impact).toList());
        List<String> codes = rows.stream().map(ScopeChangeCategory::categoryCode).toList();
        AuditEvent.Builder event = AuditEvent.of(AuditAction.VISIBLE_SCOPE_CHANGE).object(OBJECT, changeId)
                .summary("可见范围变更：" + (origin == ScopeChangeOrigin.MILL ? "申请减少资格大类" : "发起减少资格大类"))
                .reason(reason);
        if (origin == ScopeChangeOrigin.OPERATOR) {
            event.targetEnterprise(enterpriseId);
        }
        AtomicReference<ScopeChange> saved = new AtomicReference<>();
        auditLogger.run(event.build(), op -> bizTransaction.executeWithoutResult(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            ScopeChange created = new ScopeChange(changeId, ScopeChangeRules.changeNo(changeId, today),
                    buyer.buyerId(), buyer.name(), enterpriseId, qualification.enterpriseName(),
                    qualification.qualificationId(), ScopeChangeType.REDUCE, origin, target, 1, reason,
                    effectiveDate, total.available(), null, null, user.userId(), nameOf(user), now, null, null,
                    null, null, null);
            insert(created, rows, now);
            record(created, ScopeChangeAction.SUBMIT, actor, user, reason, now);
            notifier.pendingReview(created);
            AuditValues.Builder values = AuditValues.builder().put("变更单状态", target)
                    .put("类型", ScopeChangeType.REDUCE).putCodes("资格品类", codes);
            if (effectiveDate != null) {
                values.put("生效日", effectiveDate);
            }
            op.after(values.build());
            saved.set(created);
        }));
        return view(saved.get(), change -> false, change -> origin == ScopeChangeOrigin.MILL);
    }

    private ScopeChange withdraw(ScopeChange change, CurrentUser user, ScopeChangeActor actor, boolean byMill) {
        ScopeChangeStatus target = ScopeChangeStateMachine.target(change.status(), ScopeChangeTransition.WITHDRAW,
                actor);
        ScopeChangeRules.requireInitiator(change, byMill, user.userId());
        AuditEvent.Builder event = AuditEvent.of(AuditAction.VISIBLE_SCOPE_CHANGE)
                .object(OBJECT, change.changeId()).summary("可见范围变更：撤回（" + change.type().label() + "）");
        if (!byMill) {
            event.targetEnterprise(change.enterpriseId());
        }
        AtomicReference<ScopeChange> saved = new AtomicReference<>();
        auditLogger.run(event.build(), op -> bizTransaction.executeWithoutResult(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            ScopeChange after = change.with(target);
            if (!changes.update(change, after, now)) {
                throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_STATUS_CONFLICT);
            }
            changes.closeCategories(change.changeId(), now);
            record(after, ScopeChangeAction.WITHDRAW, actor, user, null, now);
            op.before(AuditValues.builder().put("变更单状态", change.status()).build());
            op.after(AuditValues.builder().put("变更单状态", target).build());
            saved.set(after);
        }));
        return saved.get();
    }

    /** 写变更单和它的大类。大类被另一张没有办完的变更单占着（两个人同时提交）时报 3916，整个事务回滚。 */
    private void insert(ScopeChange created, List<ScopeChangeCategory> rows, LocalDateTime now) {
        changes.insert(created, now);
        try {
            changes.insertCategories(rows, now);
        } catch (DuplicateKeyException e) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_ALREADY_OPEN);
        }
    }

    private void record(ScopeChange change, ScopeChangeAction action, ScopeChangeActor actor, CurrentUser user,
            String note, LocalDateTime now) {
        changes.insertRecord(new ScopeChangeRecord(ids.nextId(), change.changeId(), change.changeNo(),
                change.buyerName(), change.enterpriseId(), change.enterpriseName(), action, change.status(), actor,
                user.userId(), nameOf(user), note, now));
    }

    /** 这家企业现在有效的厂家资格。没有报 3918，不是有效的报 3923。 */
    private MillQualification effectiveQualification(long enterpriseId, LocalDate today) {
        MillQualification qualification = qualifications.findByEnterprise(enterpriseId)
                .orElseThrow(() -> new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_QUALIFICATION_NOT_FOUND));
        if (!qualification.validOn(today)) {
            throw new BizException(ScopeChangeErrorCode.SCOPE_CHANGE_QUALIFICATION_NOT_EFFECTIVE);
        }
        return qualification;
    }

    private List<RegisteredCategory> reducible(MillQualification qualification, List<String> categoryCodes,
            LocalDate today) {
        List<RegisteredCategory> valid = qualifications.categoriesOf(qualification.qualificationId()).stream()
                .filter(category -> category.validOn(today)).toList();
        Map<String, ScopeChange> open = openCodes(qualification.enterpriseId());
        Set<String> pendingRemoval = open.entrySet().stream()
                .filter(entry -> entry.getValue().type() == ScopeChangeType.REDUCE).map(Map.Entry::getKey)
                .collect(Collectors.toSet());
        return ScopeChangeRules.reducible(categoryCodes, valid, open.keySet(), pendingRemoval);
    }

    /** 这家企业被没有办完的变更单占着的大类 → 那张变更单。 */
    private Map<String, ScopeChange> openCodes(long enterpriseId) {
        List<OpenCategory> open = changes.openCategories(List.of(enterpriseId));
        Map<Long, ScopeChange> byId = changes
                .findAll(open.stream().map(OpenCategory::changeId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(ScopeChange::changeId, change -> change));
        return open.stream().filter(row -> byId.containsKey(row.changeId()))
                .collect(Collectors.toMap(OpenCategory::categoryCode, row -> byId.get(row.changeId()),
                        (first, second) -> first));
    }

    private List<ScopeChangeCategory> withImpact(long changeId, long buyerId, long enterpriseId,
            List<RegisteredCategory> chosen) {
        Map<String, ScopeImpact> found = impacts.impactOf(buyerId, enterpriseId,
                chosen.stream().map(RegisteredCategory::categoryCode).toList());
        return chosen.stream().map(category -> new ScopeChangeCategory(changeId, category.categoryCode(),
                enterpriseId, category.steel(), category.productIds(),
                found.getOrDefault(category.categoryCode(), ScopeImpact.UNKNOWN))).toList();
    }

    /** 有效的厂家都有购买主体（资格通过时建的）；读不到说明数据不一致，按资格不是有效的拒绝。 */
    private Buyer buyerOf(long enterpriseId) {
        return buyers.buyerOf(enterpriseId).orElseThrow(() -> new BizException(
                ScopeChangeErrorCode.SCOPE_CHANGE_QUALIFICATION_NOT_EFFECTIVE, "这家企业还没有购买主体，不能变更资格品类"));
    }

    private static boolean reviewableBy(ScopeChange change, CurrentUser user) {
        return change.status() == ScopeChangeStatus.PENDING_REVIEW
                && !(change.origin() == ScopeChangeOrigin.OPERATOR && change.submittedBy() == user.userId());
    }

    private static boolean withdrawableBy(ScopeChange change, CurrentUser user) {
        return change.status() == ScopeChangeStatus.PENDING_REVIEW && change.origin() == ScopeChangeOrigin.OPERATOR
                && change.submittedBy() == user.userId();
    }

    private ChangeView view(ScopeChange change, Predicate<ScopeChange> reviewable,
            Predicate<ScopeChange> withdrawable) {
        return views(List.of(change), reviewable, withdrawable).get(0);
    }

    private List<ChangeView> views(List<ScopeChange> rows, Predicate<ScopeChange> reviewable,
            Predicate<ScopeChange> withdrawable) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, List<ScopeChangeCategory>> byChange = changes
                .categoriesOf(rows.stream().map(ScopeChange::changeId).toList());
        Map<String, CategoryOption> catalog = categories.lookup(byChange.values().stream().flatMap(List::stream)
                .map(ScopeChangeCategory::categoryCode).collect(Collectors.toSet()));
        return rows.stream().map(change -> {
            List<ScopeChangeCategory> own = byChange.getOrDefault(change.changeId(), List.of());
            boolean reduce = change.type() == ScopeChangeType.REDUCE;
            return new ChangeView(change, categoryViews(own, catalog, reduce),
                    reduce ? ScopeImpact.sum(own.stream().map(ScopeChangeCategory::impact).toList()) : null,
                    reviewable.test(change), withdrawable.test(change));
        }).toList();
    }

    private List<CategoryView> categoryViews(List<ScopeChangeCategory> rows, boolean withImpact) {
        return categoryViews(rows,
                categories.lookup(rows.stream().map(ScopeChangeCategory::categoryCode).collect(Collectors.toSet())),
                withImpact);
    }

    static List<CategoryView> categoryViews(Collection<ScopeChangeCategory> rows, Map<String, CategoryOption> catalog,
            boolean withImpact) {
        return rows.stream().map(row -> {
            CategoryOption option = catalog.get(row.categoryCode());
            return new CategoryView(row.categoryCode(), option == null ? row.categoryCode() : option.name(),
                    row.steel(), row.productIds(), productNames(option, row.productIds()),
                    withImpact ? row.impact() : null);
        }).toList();
    }

    static List<String> productNames(CategoryOption option, List<Long> productIds) {
        return productIds.stream().map(id -> option == null ? String.valueOf(id)
                : option.product(id).map(ProductOption::name).orElse(String.valueOf(id))).toList();
    }

    private LocalDate today() {
        return EnterpriseTime.now(clock).toLocalDate();
    }

    /** 记录里显示的操作人：姓名，没有就用账号，再没有用用户标识。 */
    static String nameOf(CurrentUser user) {
        String name = user.userName() == null || user.userName().isBlank() ? user.account() : user.userName();
        if (name == null || name.isBlank()) {
            return Long.toString(user.userId());
        }
        return name.length() > 64 ? name.substring(0, 64) : name;
    }

    private static <T> List<T> clean(List<T> items) {
        return items == null ? List.of() : items.stream().filter(Objects::nonNull).toList();
    }

    private static void requirePageSize(int pageSize) {
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("一页 1 到 " + MAX_PAGE_SIZE + " 条");
        }
    }
}
