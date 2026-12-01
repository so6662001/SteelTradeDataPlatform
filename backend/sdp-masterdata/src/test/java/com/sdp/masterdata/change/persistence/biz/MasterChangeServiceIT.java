package com.sdp.masterdata.change.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.error.BizException;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.params.PlatformParams;
import com.sdp.masterdata.category.CategoryDirectory.CategoryNode;
import com.sdp.masterdata.category.CategoryDirectory.ProductNode;
import com.sdp.masterdata.change.ChangeActor;
import com.sdp.masterdata.change.ChangeOp;
import com.sdp.masterdata.change.ChangeOpKind;
import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.change.DictVersion;
import com.sdp.masterdata.change.HistoryTreatment;
import com.sdp.masterdata.change.MasterChange;
import com.sdp.masterdata.change.MasterChangeErrorCode;
import com.sdp.masterdata.change.MasterChangeImpact;
import com.sdp.masterdata.change.MasterChangeObject;
import com.sdp.masterdata.change.MasterChangeService.DraftCommand;
import com.sdp.masterdata.change.MasterChangeService.SubmitCommand;
import com.sdp.masterdata.change.MasterChangeStatus;
import com.sdp.masterdata.change.NormBackfillBatch;
import com.sdp.masterdata.change.NormBackfillBatchStatus;
import com.sdp.masterdata.change.NormBackfillItem;
import com.sdp.masterdata.change.NormBackfillService.Overview;
import com.sdp.masterdata.change.persistence.biz.MasterChangeItDb.FakeExecutor;
import com.sdp.masterdata.dimension.DimensionErrorCode;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 主数据变更流程在真实的 TiDB 上走（表是照迁移脚本建的临时表，it_mdc_svc_ 开头；四个改动入口是替身）。
 * 每条规则、SM-25 以外的每个转换各有用例。
 */
@SdpIntegrationTest
class MasterChangeServiceIT {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 20);
    private static final ChangeActor DRAFTER = MasterChangeItDb.DRAFTER;
    private static final ChangeActor REVIEWER = MasterChangeItDb.REVIEWER;
    private static final ChangeActor OTHER = MasterChangeItDb.OTHER;

    private static MasterChangeItDb db;

    @BeforeAll
    static void create() {
        db = new MasterChangeItDb("svc");
        db.create();
    }

    @AfterAll
    static void drop() {
        if (db != null) {
            db.close();
        }
    }

    @BeforeEach
    void setUp() {
        db.reset();
        db.today(TODAY);
        db.param(PlatformParams.DISCLOSURE_BACKFILL_FREQUENCY, "MONTHLY");
        db.param(PlatformParams.OTHER_CATEGORY_CHANGE_NOTICE_DAYS, "30");
        MasterChangeItDb.login(DRAFTER);
    }

    @AfterEach
    void logout() {
        MasterChangeItDb.logout();
    }

    // ---------------------------------------------------------------- 造单子

    private static ChangeOp op(ChangeOpKind kind, Map<String, Object> body) {
        return new ChangeOp(kind, body);
    }

    private static final ChangeOp ALIAS = op(ChangeOpKind.ALIAS_ADD,
            Map.of("valueId", 12, "aliasText", "4分管", "enterpriseId", 0, "fromPending", true));
    private static final ChangeOp MERGE = op(ChangeOpKind.MERGE_GROUP_SAVE,
            Map.of("family", "NOMINAL_DN", "members", List.of("DN15", "DN20")));
    private static final ChangeOp GRADE = op(ChangeOpKind.GRADE_CREATE, Map.of("code", "IT-T-M1-05-G"));

    private MasterChange draft(ChangeOp... ops) {
        return db.service.create(new DraftCommand("PIPE", "焊管 · 标准规格清单", null, List.of(ops)), DRAFTER);
    }

    private static SubmitCommand submitOn(LocalDate effectiveDate) {
        return new SubmitCommand("集成测试：变更原因", effectiveDate, false, false);
    }

    /** 走到指定的状态。 */
    private MasterChange changeIn(MasterChangeStatus status, ChangeOp... ops) {
        MasterChange change = draft(ops.length == 0 ? new ChangeOp[] {GRADE} : ops);
        long id = change.changeId();
        if (status == MasterChangeStatus.DRAFT) {
            return change;
        }
        change = db.service.assess(id, DRAFTER);
        if (status == MasterChangeStatus.ASSESSING) {
            return change;
        }
        change = db.service.submit(id, submitOn(TODAY.plusDays(5)), DRAFTER);
        return switch (status) {
            case IN_REVIEW -> change;
            case REJECTED -> as(REVIEWER, () -> db.service.reject(id, "数据不对", REVIEWER));
            case WITHDRAWN -> db.service.withdraw(id, DRAFTER);
            case PENDING_EFFECTIVE -> as(REVIEWER, () -> db.service.approve(id, null, REVIEWER));
            case EFFECTIVE -> {
                as(REVIEWER, () -> db.service.approve(id, null, REVIEWER));
                db.today(TODAY.plusDays(5));
                assertThat(db.activator.activate(id)).isTrue();
                db.today(TODAY);
                yield db.service.get(id);
            }
            default -> throw new IllegalArgumentException(status.name());
        };
    }

    private static <T> T as(ChangeActor actor, Callable<T> work) {
        MasterChangeItDb.login(actor);
        try {
            return work.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            MasterChangeItDb.login(DRAFTER);
        }
    }

    private static void assertCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).as(e.getMessage()).isEqualTo(expected));
    }

    private List<InMemoryAuditLogger.Row> finished() {
        return db.audit.of(AuditAction.MASTER_DATA_CHANGE).stream()
                .filter(row -> row.outcome() != AuditOutcome.STARTED).toList();
    }

    // ---------------------------------------------------------------- 整条路

    @Test
    void 从草稿到生效走一遍_每一步的状态_留痕_通知_字典版本号都对() {
        MasterChange created = draft(ALIAS, MERGE);
        assertThat(created.status()).isEqualTo(MasterChangeStatus.DRAFT);
        assertThat(created.changeNo()).isEqualTo("MDC-20261120-001");
        assertThat(created.objectType()).isEqualTo(MasterChangeObject.SPEC_VALUE);
        assertThat(created.content()).isEqualTo("登记别名或等价写法、新建或调整规格合并组");
        assertThat(created.opCount()).isEqualTo(2);
        assertThat(created.revision()).isEqualTo(1);
        assertThat(created.permissionChange()).isFalse();
        assertThat(created.submitterName()).isEqualTo("起草人甲");
        assertThat(db.service.opsOf(created)).containsExactly(ALIAS, MERGE);
        assertThat(draft(GRADE).changeNo()).as("当日序号接着数").isEqualTo("MDC-20261120-002");
        long id = created.changeId();

        MasterChange edited = db.service.update(id, 1,
                new DraftCommand("PIPE", "焊管 · 标准规格清单", "给 DN15 登记别名“4分管”", List.of(ALIAS)), DRAFTER);
        assertThat(edited.revision()).isEqualTo(2);
        assertThat(edited.content()).isEqualTo("给 DN15 登记别名“4分管”");
        assertThat(db.audit.rows()).as("草稿不是主数据的变更，不留痕").isEmpty();

        MasterChange assessed = db.service.assess(id, DRAFTER);
        assertThat(assessed.status()).isEqualTo(MasterChangeStatus.ASSESSING);
        MasterChangeImpact impact = db.service.impactOf(assessed);
        assertThat(impact.rows()).extracting(MasterChangeImpact.Row::before).containsExactly("旧");
        assertThat(impact.history().treatment()).isEqualTo(HistoryTreatment.BACKFILL_BATCH);
        assertThat(impact.backfill()).hasSize(1);
        assertThat(impact.permission()).isNull();
        assertThat(impact.version()).contains("标准规格清单与标准取值表");
        FakeExecutor.Call trial = db.executor.calls.get(db.executor.calls.size() - 1);
        assertThat(trial.trial()).isTrue();
        assertThat(trial.inTransaction()).as("试做在事务里，做完回滚").isTrue();
        assertThat(trial.context().effectiveDate()).as("还没有生效日期时试做按当天").isEqualTo(TODAY);

        assertThat(db.service.backToEdit(id, DRAFTER).status()).isEqualTo(MasterChangeStatus.DRAFT);
        db.service.assess(id, DRAFTER);

        MasterChange submitted = db.service.submit(id, submitOn(TODAY.plusDays(5)), DRAFTER);
        assertThat(submitted.status()).isEqualTo(MasterChangeStatus.IN_REVIEW);
        assertThat(submitted.reason()).isEqualTo("集成测试：变更原因");
        assertThat(submitted.effectiveDate()).isEqualTo(TODAY.plusDays(5));
        assertThat(submitted.submittedAt()).isEqualTo(db.clock.now());
        assertThat(submitted.noticeDays()).isNull();
        List<NotificationRequest> pending = db.notifications.of(NotifyEvent.OP_MASTER_DATA_TASK_PENDING);
        assertThat(pending).hasSize(1);
        assertThat(pending.get(0).variables()).containsEntry("item", "主数据变更待复核");
        assertThat(pending.get(0).enterpriseId()).isNull();

        MasterChange approved = as(REVIEWER, () -> db.service.approve(id, "同意", REVIEWER));
        assertThat(approved.status()).isEqualTo(MasterChangeStatus.PENDING_EFFECTIVE);
        assertThat(approved.reviewerId()).isEqualTo(REVIEWER.userId());
        assertThat(approved.reviewerName()).isEqualTo("复核人乙");
        assertThat(approved.reviewComment()).isEqualTo("同意");
        assertThat(approved.noticePending()).isZero();
        assertThat(db.executor.live()).as("复核通过不让主数据生效").isEmpty();
        List<NormBackfillItem> items = db.backfill.itemsOfChange(id);
        assertThat(items).hasSize(1);
        assertThat(items.get(0).dimLogId()).as("变更还没生效").isNull();

        assertThat(db.activator.activateDue()).as("没到生效日期").isZero();
        assertThat(db.activator.activate(id)).isFalse();
        assertThat(db.service.get(id).status()).isEqualTo(MasterChangeStatus.PENDING_EFFECTIVE);

        db.today(TODAY.plusDays(5));
        MasterChangeItDb.logout();
        assertThat(db.activator.activateDue()).isEqualTo(1);
        MasterChange effective = db.service.get(id);
        assertThat(effective.status()).isEqualTo(MasterChangeStatus.EFFECTIVE);
        assertThat(effective.activatedAt()).isEqualTo(db.clock.now());
        assertThat(db.executor.live()).hasSize(1);
        FakeExecutor.Call live = db.executor.live().get(0);
        assertThat(live.inTransaction()).isTrue();
        assertThat(live.ops()).containsExactly(ALIAS);
        assertThat(live.context().changeNo()).isEqualTo("MDC-20261120-001");
        assertThat(live.context().operatorId()).isEqualTo(DRAFTER.userId());
        assertThat(live.context().reason()).isEqualTo("集成测试：变更原因");
        assertThat(live.context().reviewedAt()).isEqualTo(approved.reviewedAt());
        assertThat(live.context().effectiveDate()).isEqualTo(TODAY.plusDays(5));
        assertThat(db.executor.calls.stream().filter(FakeExecutor.Call::trial).skip(2)
                .map(call -> call.context().effectiveDate())).as("提交和复核时的试做按填的生效日期")
                .containsOnly(TODAY.plusDays(5));
        assertThat(db.backfill.itemsOfChange(id).get(0).dimLogId()).isEqualTo(FakeExecutor.logIdOf(0));
        assertThat(db.activator.activateDue()).as("只生效一次").isZero();

        DictVersion values = db.dictVersions.current(DictType.DIMENSION_VALUES);
        assertThat(values.seq()).isEqualTo(2);
        assertThat(values.label()).isEqualTo("2026.11.02");
        assertThat(values.changeRef()).isEqualTo("MDC-20261120-001");
        assertThat(db.dictVersions.current(DictType.CATEGORY).seq()).as("没动的字典版本号不变").isEqualTo(1);
        assertThat(db.dictVersions.history(DictType.DIMENSION_VALUES, 10)).extracting(DictVersion::label)
                .containsExactly("2026.11.02", "2026.11.01");

        List<InMemoryAuditLogger.Row> rows = finished();
        assertThat(rows).extracting(row -> row.event().summary()).containsExactly(
                "提交主数据变更：焊管 · 标准规格清单", "复核通过主数据变更：焊管 · 标准规格清单",
                "主数据变更生效：焊管 · 标准规格清单");
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.outcome()).isEqualTo(AuditOutcome.SUCCESS);
            assertThat(row.event().refNo()).isEqualTo("MDC-20261120-001");
            assertThat(row.event().objectType()).isEqualTo("MASTER_CHANGE");
        });
        assertThat(rows.get(2).actor().toString()).as("生效是定时任务做的").contains("主数据变更生效");
    }

    // ---------------------------------------------------------------- 状态机：不允许的转换

    @Test
    void 每个状态下_状态图里没有的操作一律拒绝_状态不变() {
        for (MasterChangeStatus status : MasterChangeStatus.values()) {
            MasterChange change = changeIn(status);
            long id = change.changeId();
            List<String> rejected = new ArrayList<>();
            Map<String, ThrowingCallable> operations = Map.of(
                    "改内容", () -> db.service.update(id, change.revision(),
                            new DraftCommand(null, "改", null, List.of(GRADE)), DRAFTER),
                    "放弃", () -> db.service.discard(id, DRAFTER),
                    "影响评估", () -> db.service.assess(id, DRAFTER),
                    "返回修改", () -> db.service.backToEdit(id, DRAFTER),
                    "提交", () -> db.service.submit(id, submitOn(TODAY.plusDays(5)), DRAFTER),
                    "复核通过", () -> as(REVIEWER, () -> db.service.approve(id, null, REVIEWER)),
                    "驳回", () -> as(REVIEWER, () -> db.service.reject(id, "不行", REVIEWER)),
                    "撤回", () -> db.service.withdraw(id, DRAFTER),
                    "退回草稿", () -> db.service.reopen(id, DRAFTER));
            Set<String> allowed = switch (status) {
                case DRAFT -> Set.of("改内容", "放弃", "影响评估");
                case ASSESSING -> Set.of("返回修改", "提交");
                case IN_REVIEW -> Set.of("复核通过", "驳回", "撤回");
                case REJECTED, WITHDRAWN -> Set.of("退回草稿");
                case PENDING_EFFECTIVE, EFFECTIVE -> Set.of();
            };
            operations.forEach((name, operation) -> {
                if (!allowed.contains(name)) {
                    assertCode(operation, MasterChangeErrorCode.STATUS_INVALID);
                    rejected.add(name);
                }
            });
            assertThat(rejected).as(status.name()).hasSize(operations.size() - allowed.size());
            assertThat(db.service.get(id).status()).as(status + " 被拒绝以后状态不变").isEqualTo(status);
        }
        assertThat(db.executor.live()).as("只有走到已生效的那一张生效过").hasSize(1);
    }

    @Test
    void 已生效_没到期的_已经不是待生效的_生效任务都不动() {
        MasterChange effective = changeIn(MasterChangeStatus.EFFECTIVE);
        db.today(TODAY.plusDays(30));
        assertThat(db.activator.activate(effective.changeId())).isFalse();
        for (MasterChangeStatus status : List.of(MasterChangeStatus.DRAFT, MasterChangeStatus.ASSESSING,
                MasterChangeStatus.IN_REVIEW, MasterChangeStatus.REJECTED, MasterChangeStatus.WITHDRAWN)) {
            db.today(TODAY);
            MasterChange change = changeIn(status);
            db.today(TODAY.plusDays(30));
            assertThat(db.activator.activate(change.changeId())).as(status.name()).isFalse();
            assertThat(db.service.get(change.changeId()).status()).isEqualTo(status);
        }
        assertThat(db.activator.activateDue()).isZero();
        assertThat(db.activator.activate(404L)).isFalse();
        assertThat(db.executor.live()).hasSize(1);
    }

    @Test
    void 驳回要写意见_驳回和撤回以后退回草稿再改再提() {
        MasterChange inReview = changeIn(MasterChangeStatus.IN_REVIEW);
        long id = inReview.changeId();
        assertCode(() -> as(REVIEWER, () -> db.service.reject(id, " ", REVIEWER)),
                MasterChangeErrorCode.CHANGE_INVALID);
        MasterChange rejected = as(REVIEWER, () -> db.service.reject(id, "生效日期太近", REVIEWER));
        assertThat(rejected.status()).isEqualTo(MasterChangeStatus.REJECTED);
        assertThat(rejected.reviewComment()).isEqualTo("生效日期太近");

        MasterChange reopened = db.service.reopen(id, DRAFTER);
        assertThat(reopened.status()).isEqualTo(MasterChangeStatus.DRAFT);
        assertThat(reopened.revision()).isEqualTo(inReview.revision() + 1);
        assertThat(reopened.reviewComment()).as("驳回意见留着给起草人看").isEqualTo("生效日期太近");
        db.service.assess(id, DRAFTER);
        MasterChange again = db.service.submit(id, submitOn(TODAY.plusDays(9)), DRAFTER);
        assertThat(again.status()).isEqualTo(MasterChangeStatus.IN_REVIEW);
        assertThat(again.reviewerId()).as("重新提交以后上一次的复核结论清掉").isNull();
        assertThat(db.notifications.of(NotifyEvent.OP_MASTER_DATA_TASK_PENDING)).as("两次提交各通知一次").hasSize(2);

        MasterChange withdrawn = db.service.withdraw(id, DRAFTER);
        assertThat(withdrawn.status()).isEqualTo(MasterChangeStatus.WITHDRAWN);
        assertThat(withdrawn.withdrawnAt()).isNotNull();
        assertThat(db.service.reopen(id, DRAFTER).status()).isEqualTo(MasterChangeStatus.DRAFT);
        assertThat(finished()).extracting(row -> row.event().summary().substring(0, 2))
                .containsExactly("提交", "驳回", "提交", "撤回");
    }

    @Test
    void 放弃草稿就是删掉_单号让给下一张() {
        MasterChange first = draft(GRADE);
        MasterChange second = draft(GRADE);
        db.service.discard(second.changeId(), DRAFTER);
        assertCode(() -> db.service.get(second.changeId()), MasterChangeErrorCode.CHANGE_NOT_FOUND);
        assertThat(draft(GRADE).changeNo()).isEqualTo(second.changeNo());
        assertThat(db.service.page(null, null, 10).items()).extracting(MasterChange::changeId)
                .contains(first.changeId()).doesNotContain(second.changeId());
    }

    // ---------------------------------------------------------------- 谁能做

    @Test
    void 草稿只有起草人能动_撤回只有提交人() {
        MasterChange change = draft(GRADE);
        long id = change.changeId();
        assertCode(() -> db.service.update(id, 1, new DraftCommand(null, "改", null, List.of(GRADE)), OTHER),
                MasterChangeErrorCode.NOT_SUBMITTER);
        assertCode(() -> db.service.discard(id, OTHER), MasterChangeErrorCode.NOT_SUBMITTER);
        assertCode(() -> db.service.assess(id, OTHER), MasterChangeErrorCode.NOT_SUBMITTER);
        db.service.assess(id, DRAFTER);
        assertCode(() -> db.service.backToEdit(id, OTHER), MasterChangeErrorCode.NOT_SUBMITTER);
        assertCode(() -> db.service.submit(id, submitOn(TODAY.plusDays(5)), OTHER),
                MasterChangeErrorCode.NOT_SUBMITTER);
        db.service.submit(id, submitOn(TODAY.plusDays(5)), DRAFTER);
        assertCode(() -> db.service.withdraw(id, OTHER), MasterChangeErrorCode.NOT_SUBMITTER);
        as(REVIEWER, () -> db.service.reject(id, "不行", REVIEWER));
        assertCode(() -> db.service.reopen(id, OTHER), MasterChangeErrorCode.NOT_SUBMITTER);
        assertThat(db.service.get(id).status()).isEqualTo(MasterChangeStatus.REJECTED);
    }

    @Test
    void 提交人不能复核自己的变更_服务里挡一次_更新的条件里再挡一次() {
        MasterChange change = changeIn(MasterChangeStatus.IN_REVIEW);
        long id = change.changeId();
        assertCode(() -> db.service.approve(id, null, DRAFTER), MasterChangeErrorCode.SELF_REVIEW);
        assertCode(() -> db.service.reject(id, "自己驳回", DRAFTER), MasterChangeErrorCode.SELF_REVIEW);
        // 绕过服务直接改：条件里带着“复核人不是提交人”，改不到
        assertThat(db.store.review(id, MasterChangeStatus.PENDING_EFFECTIVE, DRAFTER.userId(), "自己", null, 0,
                db.clock.now())).isFalse();
        assertThat(db.service.get(id).status()).isEqualTo(MasterChangeStatus.IN_REVIEW);
        assertThat(finished()).as("被拒绝的复核没有留下“做过”的痕迹").hasSize(1);
    }

    // ---------------------------------------------------------------- 并发

    @Test
    void 两个人同时复核同一张_只有一个成() throws Exception {
        for (int round = 0; round < 5; round++) {
            MasterChange change = changeIn(MasterChangeStatus.IN_REVIEW, ALIAS);
            long id = change.changeId();
            List<Callable<MasterChange>> racers = List.of(
                    () -> as(REVIEWER, () -> db.service.approve(id, "甲通过", REVIEWER)),
                    () -> as(OTHER, () -> db.service.reject(id, "乙驳回", OTHER)),
                    () -> as(OTHER, () -> db.service.approve(id, "乙通过", OTHER)));
            int won = race(racers);
            assertThat(won).as("第 " + round + " 轮").isEqualTo(1);
            MasterChange after = db.service.get(id);
            assertThat(after.status()).isIn(MasterChangeStatus.PENDING_EFFECTIVE, MasterChangeStatus.REJECTED);
            assertThat(db.backfill.itemsOfChange(id)).as("待回补项只在通过的那一次生成，最多一条")
                    .hasSize(after.status() == MasterChangeStatus.PENDING_EFFECTIVE ? 1 : 0);
        }
    }

    @Test
    void 两个实例同时让同一张生效_只生效一次_字典版本号只加一() throws Exception {
        MasterChange change = changeIn(MasterChangeStatus.PENDING_EFFECTIVE, ALIAS);
        db.today(TODAY.plusDays(5));
        Callable<Boolean> activate = () -> db.activator.activate(change.changeId());
        int won = 0;
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return activate.call();
                }));
            }
            start.countDown();
            for (Future<Boolean> future : futures) {
                if (future.get()) {
                    won++;
                }
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(won).isEqualTo(1);
        MasterChange after = db.service.get(change.changeId());
        assertThat(after.status()).isEqualTo(MasterChangeStatus.EFFECTIVE);
        assertThat(after.applyAttempts()).as("输掉的不算生效失败").isZero();
        assertThat(db.dictVersions.current(DictType.DIMENSION_VALUES).seq()).isEqualTo(2);
        assertThat(db.backfill.itemsOfChange(change.changeId())).hasSize(1);
    }

    @Test
    void 草稿被别处改过以后_拿旧的修订号改不到() {
        MasterChange change = draft(GRADE);
        long id = change.changeId();
        db.service.update(id, 1, new DraftCommand(null, "第一次改", null, List.of(GRADE)), DRAFTER);
        assertCode(() -> db.service.update(id, 1, new DraftCommand(null, "拿旧的再改", null, List.of(GRADE)),
                DRAFTER), MasterChangeErrorCode.STATE_CHANGED);
        assertThat(db.service.get(id).target()).isEqualTo("第一次改");
        // 评估和提交之间内容变不了：评估以后只能先返回修改，修订号随之加一，旧的评估作废
        MasterChange assessed = db.service.assess(id, DRAFTER);
        assertThat(db.store.submit(id, assessed.revision() - 1, DRAFTER.userId(), "{}", "原因", TODAY, false, false,
                null, db.clock.now())).as("修订号对不上的提交改不到").isFalse();
    }

    private static int race(List<Callable<MasterChange>> racers) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(racers.size());
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Boolean>> futures = new ArrayList<>();
            for (Callable<MasterChange> racer : racers) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        racer.call();
                        return true;
                    } catch (BizException e) {
                        assertThat(e.errorCode()).isIn(MasterChangeErrorCode.STATE_CHANGED,
                                MasterChangeErrorCode.STATUS_INVALID);
                        return false;
                    }
                }));
            }
            start.countDown();
            int won = 0;
            for (Future<Boolean> future : futures) {
                if (future.get()) {
                    won++;
                }
            }
            return won;
        } finally {
            pool.shutdownNow();
        }
    }

    // ---------------------------------------------------------------- 内容、原因、生效日期

    @Test
    void 草稿和提交的内容不对的拒绝() {
        assertCode(() -> db.service.create(new DraftCommand(null, " ", null, List.of(GRADE)), DRAFTER),
                MasterChangeErrorCode.CHANGE_INVALID);
        assertCode(() -> db.service.create(new DraftCommand("pipe", "对象", null, List.of(GRADE)), DRAFTER),
                MasterChangeErrorCode.CHANGE_INVALID);
        assertCode(() -> db.service.create(new DraftCommand(null, "对象", null, List.of()), DRAFTER),
                MasterChangeErrorCode.CHANGE_INVALID);
        assertCode(() -> db.service.create(new DraftCommand(null, "对象", null,
                List.of(op(ChangeOpKind.GRADE_UPDATE, Map.of("code", "少了标识")))), DRAFTER),
                MasterChangeErrorCode.CHANGE_INVALID);
        assertCode(() -> db.service.get(404L), MasterChangeErrorCode.CHANGE_NOT_FOUND);

        MasterChange change = changeIn(MasterChangeStatus.ASSESSING);
        long id = change.changeId();
        assertCode(() -> db.service.submit(id, new SubmitCommand(" ", TODAY.plusDays(1), false, false), DRAFTER),
                MasterChangeErrorCode.CHANGE_INVALID);
        assertCode(() -> db.service.submit(id, new SubmitCommand("原因", null, false, false), DRAFTER),
                MasterChangeErrorCode.EFFECTIVE_DATE_INVALID);
        assertCode(() -> db.service.submit(id, new SubmitCommand("原因", TODAY.minusDays(1), false, false), DRAFTER),
                MasterChangeErrorCode.EFFECTIVE_DATE_INVALID);
        assertThat(db.service.get(id).status()).isEqualTo(MasterChangeStatus.ASSESSING);
        assertThat(db.service.submit(id, new SubmitCommand("原因", TODAY, false, false), DRAFTER).effectiveDate())
                .as("不是大类变更的可以当天生效").isEqualTo(TODAY);
    }

    @Test
    void 只有可以申请重算的变更才能勾申请重算() {
        MasterChange noRecalc = changeIn(MasterChangeStatus.ASSESSING, GRADE);
        assertCode(() -> db.service.submit(noRecalc.changeId(),
                new SubmitCommand("原因", TODAY.plusDays(1), true, false), DRAFTER),
                MasterChangeErrorCode.RECALC_NOT_APPLICABLE);
        MasterChange backfill = changeIn(MasterChangeStatus.ASSESSING, ALIAS);
        assertCode(() -> db.service.submit(backfill.changeId(),
                new SubmitCommand("原因", TODAY.plusDays(1), true, false), DRAFTER),
                MasterChangeErrorCode.RECALC_NOT_APPLICABLE);
        MasterChange merge = changeIn(MasterChangeStatus.ASSESSING, MERGE);
        assertThat(db.service.impactOf(merge).history().treatment()).isEqualTo(HistoryTreatment.RECALC_ON_REQUEST);
        assertThat(db.service.submit(merge.changeId(), new SubmitCommand("原因", TODAY.plusDays(1), true, false),
                DRAFTER).recalcRequested()).isTrue();
    }

    @Test
    void 操作不合模块的规则_评估_提交_复核时都报那个模块的错误码_状态不变() {
        MasterChange change = draft(ALIAS, MERGE);
        long id = change.changeId();
        db.executor.rejectInTrial = ChangeOpKind.MERGE_GROUP_SAVE;
        assertThatThrownBy(() -> db.service.assess(id, DRAFTER)).isInstanceOfSatisfying(BizException.class, e -> {
            assertThat(e.errorCode()).isEqualTo(DimensionErrorCode.STATE_CHANGED);
            assertThat(e.getMessage()).contains("第 2 个操作");
        });
        assertThat(db.service.get(id).status()).isEqualTo(MasterChangeStatus.DRAFT);

        db.executor.rejectInTrial = null;
        db.service.assess(id, DRAFTER);
        db.executor.rejectInTrial = ChangeOpKind.ALIAS_ADD;
        assertCode(() -> db.service.submit(id, submitOn(TODAY.plusDays(5)), DRAFTER), DimensionErrorCode.STATE_CHANGED);
        assertThat(db.service.get(id).status()).isEqualTo(MasterChangeStatus.ASSESSING);

        db.executor.rejectInTrial = null;
        db.service.submit(id, submitOn(TODAY.plusDays(5)), DRAFTER);
        db.executor.rejectInTrial = ChangeOpKind.ALIAS_ADD;
        assertCode(() -> as(REVIEWER, () -> db.service.approve(id, null, REVIEWER)), DimensionErrorCode.STATE_CHANGED);
        assertThat(db.service.get(id).status()).isEqualTo(MasterChangeStatus.IN_REVIEW);
        assertThat(db.backfill.itemsOfChange(id)).isEmpty();
    }

    // ---------------------------------------------------------------- 到期生效没成

    @Test
    void 生效时有一个操作不成_整张单回滚_仍是待生效_记下原因_过一会儿再试() {
        MasterChange change = changeIn(MasterChangeStatus.PENDING_EFFECTIVE, ALIAS, MERGE);
        long id = change.changeId();
        db.today(TODAY.plusDays(5));
        MasterChangeItDb.logout();
        db.executor.rejectLive = ChangeOpKind.MERGE_GROUP_SAVE;

        assertThat(db.activator.activateDue()).isZero();
        MasterChange failed = db.service.get(id);
        assertThat(failed.status()).as("状态的更新和各个操作在一个事务里，一起回滚").isEqualTo(
                MasterChangeStatus.PENDING_EFFECTIVE);
        assertThat(failed.activatedAt()).isNull();
        assertThat(failed.applyAttempts()).isEqualTo(1);
        assertThat(failed.applyError()).contains("第 2 个操作");
        assertThat(failed.nextAttemptAt()).isEqualTo(db.clock.now().plusMinutes(1));
        assertThat(db.dictVersions.current(DictType.DIMENSION_VALUES).seq()).as("字典版本号没有加").isEqualTo(1);
        assertThat(db.backfill.itemsOfChange(id).get(0).dimLogId()).isNull();
        InMemoryAuditLogger.Row last = finished().get(finished().size() - 1);
        assertThat(last.outcome()).isEqualTo(AuditOutcome.FAILURE);

        assertThat(db.activator.activateDue()).as("没到再试的时间，这一轮不碰它").isZero();
        assertThat(db.service.get(id).applyAttempts()).isEqualTo(1);

        db.instant.set(db.instant.get().plusSeconds(61));
        assertThat(db.activator.activateDue()).isZero();
        assertThat(db.service.get(id).applyAttempts()).isEqualTo(2);
        assertThat(db.service.get(id).nextAttemptAt()).isEqualTo(db.clock.now().plusMinutes(2));

        db.executor.rejectLive = null;
        db.instant.set(db.instant.get().plusSeconds(121));
        assertThat(db.activator.activateDue()).isEqualTo(1);
        MasterChange effective = db.service.get(id);
        assertThat(effective.status()).isEqualTo(MasterChangeStatus.EFFECTIVE);
        assertThat(effective.applyError()).isNull();
        assertThat(db.dictVersions.current(DictType.DIMENSION_VALUES).seq()).isEqualTo(2);
    }

    // ---------------------------------------------------------------- 大类变更按权限变更管理

    /** 正式品类树里一个有两个以上品名的大类和另一个大类。 */
    private record Pick(CategoryNode source, ProductNode moved, ProductNode stays, CategoryNode target) {
    }

    private Pick pick() {
        List<CategoryNode> nodes = db.categories.tree().categories();
        CategoryNode source = nodes.stream().filter(node -> node.products().stream()
                .filter(product -> !product.product().longTail()).count() >= 2).findFirst().orElseThrow();
        List<ProductNode> products = source.products().stream().filter(p -> !p.product().longTail()).toList();
        CategoryNode target = nodes.stream().filter(node -> node != source).findFirst().orElseThrow();
        return new Pick(source, products.get(0), products.get(1), target);
    }

    private MasterChange permissionDraft(Pick pick) {
        return db.service.create(new DraftCommand(pick.source().category().code(), "大类调整", null,
                List.of(op(ChangeOpKind.PRODUCT_MOVE, Map.of("productId", pick.moved().product().productId(),
                        "targetCategoryId", pick.target().category().categoryId())))), DRAFTER);
    }

    @Test
    void 大类变更_列出受影响的厂家和下游_要确认_要留出公示期_通知按已登记的事件发() {
        Pick pick = pick();
        String source = pick.source().category().code();
        String target = pick.target().category().code();
        long moved = pick.moved().product().productId();
        db.audience.mill(9_605_101L, "集成测试甲厂", Map.of(source, Set.of(moved)))
                .mill(9_605_102L, "集成测试乙厂", Map.of(source, Set.of(pick.stays().product().productId())))
                .mill(9_605_103L, "集成测试丙厂", Map.of("IT_T_M1_05_OTHER", Set.of(1L)))
                .downstream(9_605_201L, Set.of(source)).downstream(9_605_202L, Set.of(target))
                .downstream(9_605_203L, Set.of("IT_T_M1_05_OTHER"));

        MasterChange change = permissionDraft(pick);
        assertThat(change.permissionChange()).isTrue();
        long id = change.changeId();
        MasterChangeImpact impact = db.service.impactOf(db.service.assess(id, DRAFTER));
        MasterChangeImpact.Permission permission = impact.permission();
        assertThat(permission.categoryCodes()).containsExactlyInAnyOrder(source, target);
        assertThat(permission.mills()).extracting(MasterChangeImpact.MillScope::name)
                .containsExactly("集成测试甲厂", "集成测试乙厂");
        assertThat(permission.mills().get(0).after()).containsExactly(target);
        assertThat(permission.mills().get(0).ownProducts()).containsExactly(pick.moved().product().name());
        assertThat(permission.mills().get(1).after()).containsExactly(source);
        assertThat(permission.mills().get(1).note()).contains("范围缩小");
        assertThat(permission.losses()).isEmpty();
        assertThat(permission.objects()).extracting(MasterChangeImpact.AffectedObject::count).containsExactly(2, 2);
        assertThat(permission.noticeDays()).isEqualTo(30);
        assertThat(permission.earliestEffectiveDate()).isEqualTo(TODAY.plusDays(30));
        assertThat(impact.history().treatment()).isEqualTo(HistoryTreatment.NO_RECALC);

        assertCode(() -> db.service.submit(id, new SubmitCommand("原因", TODAY.plusDays(30), false, false), DRAFTER),
                MasterChangeErrorCode.IMPACT_NOT_ACKED);
        assertCode(() -> db.service.submit(id, new SubmitCommand("原因", TODAY.plusDays(29), false, true), DRAFTER),
                MasterChangeErrorCode.NOTICE_PERIOD);
        MasterChange submitted = db.service.submit(id, new SubmitCommand("原因", TODAY.plusDays(30), false, true),
                DRAFTER);
        assertThat(submitted.noticeDays()).isEqualTo(30);
        assertThat(submitted.impactAcked()).isTrue();

        // 复核拖了一天：离生效日期不够公示期了，不能通过
        db.today(TODAY.plusDays(1));
        assertCode(() -> as(REVIEWER, () -> db.service.approve(id, null, REVIEWER)),
                MasterChangeErrorCode.NOTICE_PERIOD);
        db.today(TODAY);
        MasterChange approved = as(REVIEWER, () -> db.service.approve(id, null, REVIEWER));
        assertThat(approved.noticePending()).as("复核通过后的通知已经发完").isZero();
        List<NotificationRequest> progress = db.notifications.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS);
        assertThat(progress).extracting(NotificationRequest::enterpriseId).containsExactly(9_605_101L, 9_605_102L);
        assertThat(progress).allSatisfy(request -> assertThat(request.variables()).containsEntry("status", "已复核"));
        List<NotificationRequest> confirm = db.notifications.of(NotifyEvent.DN_CATEGORY_TREE_CHANGE_CONFIRM);
        assertThat(confirm).extracting(NotificationRequest::enterpriseId).containsExactly(9_605_201L, 9_605_202L);
        assertThat(confirm.get(0).variables()).containsEntry("effectiveDate", TODAY.plusDays(30).toString());

        db.today(TODAY.plusDays(30));
        assertThat(db.activator.activateDue()).isEqualTo(1);
        assertThat(db.service.get(id).noticePending()).isZero();
        assertThat(db.notifications.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS)).hasSize(4);
        assertThat(db.notifications.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS).subList(2, 4))
                .allSatisfy(request -> assertThat(request.variables()).containsEntry("status", "已生效"));
        assertThat(db.dictVersions.current(DictType.CATEGORY).seq()).isEqualTo(2);
    }

    @Test
    void 有厂家会失去范围时拦住不让提交_影响评估里写明是谁() {
        Pick pick = pick();
        String source = pick.source().category().code();
        db.audience.mill(9_605_111L, "集成测试丁厂", Map.of(source, Set.of(pick.stays().product().productId())));
        MasterChange change = db.service.create(new DraftCommand(source, "停用大类", null,
                List.of(op(ChangeOpKind.CATEGORY_UPDATE, Map.of("categoryId", pick.source().category().categoryId(),
                        "status", "DISABLED")))), DRAFTER);
        long id = change.changeId();
        MasterChangeImpact impact = db.service.impactOf(db.service.assess(id, DRAFTER));
        assertThat(impact.permission().losses()).hasSize(1);
        assertThat(impact.permission().losses().get(0)).contains("集成测试丁厂").contains("没有去向");
        assertThat(impact.warnings()).anyMatch(warning -> warning.contains("集成测试丁厂"));

        assertThatThrownBy(() -> db.service.submit(id, new SubmitCommand("原因", TODAY.plusDays(60), false, true),
                DRAFTER)).isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(MasterChangeErrorCode.SCOPE_LOSS);
                    assertThat(e.getMessage()).contains("集成测试丁厂");
                });
        assertThat(db.service.get(id).status()).isEqualTo(MasterChangeStatus.ASSESSING);

        // 提交以后才有厂家取得这个大类的资格：复核时再评估一遍，也拦住
        db.audience.clear();
        db.service.submit(id, new SubmitCommand("原因", TODAY.plusDays(60), false, true), DRAFTER);
        db.audience.mill(9_605_112L, "集成测试戊厂", Map.of(source, Set.of()));
        assertCode(() -> as(REVIEWER, () -> db.service.approve(id, null, REVIEWER)), MasterChangeErrorCode.SCOPE_LOSS);
        assertThat(db.service.get(id).status()).isEqualTo(MasterChangeStatus.IN_REVIEW);
    }

    @Test
    void 公示期天数读参数_通知没发完的下一轮接着发() {
        db.param(PlatformParams.OTHER_CATEGORY_CHANGE_NOTICE_DAYS, "7");
        Pick pick = pick();
        db.audience.mill(9_605_121L, "集成测试己厂", Map.of(pick.source().category().code(),
                Set.of(pick.moved().product().productId())));
        MasterChange change = permissionDraft(pick);
        long id = change.changeId();
        db.service.assess(id, DRAFTER);
        assertCode(() -> db.service.submit(id, new SubmitCommand("原因", TODAY.plusDays(6), false, true), DRAFTER),
                MasterChangeErrorCode.NOTICE_PERIOD);
        db.service.submit(id, new SubmitCommand("原因", TODAY.plusDays(7), false, true), DRAFTER);
        // 复核那一刻通知没发成（这里直接改标记来摆出这个局面）：生效任务的下一轮补发
        as(REVIEWER, () -> db.service.approve(id, null, REVIEWER));
        db.notifications.clear();
        db.biz.update("UPDATE " + db.itName("master_change") + " SET notice_pending = 1 WHERE change_id = ?", id);
        assertThat(db.notifier.dispatchPending()).isEqualTo(1);
        assertThat(db.notifications.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS)).hasSize(1);
        assertThat(db.service.get(id).noticePending()).isZero();
        assertThat(db.notifier.dispatchPending()).isZero();
    }

    @Test
    void 分段发布新版本_复核通过后给有这个品名所在大类资格的厂家发分段变更公告() {
        Pick pick = pick();
        long productId = pick.moved().product().productId();
        db.audience.mill(9_605_131L, "集成测试庚厂", Map.of(pick.source().category().code(), Set.of(productId)))
                .mill(9_605_132L, "集成测试辛厂", Map.of("IT_T_M1_05_OTHER", Set.of(1L)));
        MasterChange change = changeIn(MasterChangeStatus.PENDING_EFFECTIVE, op(ChangeOpKind.BAND_PUBLISH,
                Map.of("productId", productId, "dimId", 71032, "kind", "CUT", "bands", List.of(Map.of("name", "全部")))));
        assertThat(change.noticePending()).isZero();
        List<NotificationRequest> notices = db.notifications.of(NotifyEvent.UP_DISCLOSURE_GRAIN_NOTICE);
        assertThat(notices).extracting(NotificationRequest::enterpriseId).containsExactly(9_605_131L);
        assertThat(notices.get(0).variables()).containsEntry("effectiveDate", TODAY.plusDays(5).toString());
        assertThat(db.notifications.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS)).isEmpty();
    }

    // ---------------------------------------------------------------- 归一回补批次

    @Test
    void 规格归一类的操作复核通过后生成待回补项_挂到下一个回补生效日的批次_别的操作不生成() {
        MasterChange first = changeIn(MasterChangeStatus.PENDING_EFFECTIVE, ALIAS, MERGE, GRADE,
                op(ChangeOpKind.STD_VALUE_ADD, Map.of("productId", 700501, "dimId", 71031, "value", "DN8")));
        List<NormBackfillItem> items = db.backfill.itemsOfChange(first.changeId());
        assertThat(items).extracting(NormBackfillItem::opIndex).as("合并组和材质不在回补范围内").containsExactly(0, 3);
        NormBackfillItem item = items.get(0);
        assertThat(item.changeNo()).isEqualTo(first.changeNo());
        assertThat(item.changeType()).isEqualTo("ALIAS_ADD");
        assertThat(item.productName()).isEqualTo("焊管");
        assertThat(item.changeText()).contains("4分管");
        assertThat(item.targetSpec()).isEqualTo("DN15");
        assertThat(item.handlerName()).isEqualTo("起草人甲");
        assertThat(item.reviewerName()).isEqualTo("复核人乙");
        assertThat(item.reviewedAt()).isEqualTo(first.reviewedAt());
        assertThat(item.changeEffectiveDate()).isEqualTo(TODAY.plusDays(5));
        assertThat(item.enterpriseCount()).as("执行时才统计").isNull();
        assertThat(item.rowCount()).isNull();
        assertThat(item.doneNote()).isNull();

        NormBackfillBatch batch = db.backfill.batch(item.batchId());
        assertThat(batch.effectiveDate()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(batch.status()).isEqualTo(NormBackfillBatchStatus.PENDING);
        assertThat(batch.startedAt()).isNull();

        // 第二张单挂到同一个批次；生效日期在回补生效日之后的挂到再下一批
        MasterChange second = changeIn(MasterChangeStatus.PENDING_EFFECTIVE, ALIAS);
        assertThat(db.backfill.itemsOfChange(second.changeId()).get(0).batchId()).isEqualTo(batch.batchId());
        MasterChange late = draft(ALIAS);
        db.service.assess(late.changeId(), DRAFTER);
        db.service.submit(late.changeId(), submitOn(LocalDate.of(2026, 12, 2)), DRAFTER);
        as(REVIEWER, () -> db.service.approve(late.changeId(), null, REVIEWER));
        NormBackfillBatch next = db.backfill.batch(db.backfill.itemsOfChange(late.changeId()).get(0).batchId());
        assertThat(next.effectiveDate()).isEqualTo(LocalDate.of(2027, 1, 1));

        Overview overview = db.backfill.overview();
        assertThat(overview.nextEffectiveDate()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(overview.frequency()).isEqualTo("MONTHLY");
        assertThat(overview.minBackfillBatch()).isEqualTo(10);
        assertThat(overview.k()).isEqualTo(5);
        assertThat(overview.batch()).contains(batch);
        assertThat(overview.itemCount()).isEqualTo(3);
        assertThat(db.backfill.batches(null, 10).items()).extracting(NormBackfillBatch::effectiveDate)
                .containsExactly(LocalDate.of(2027, 1, 1), LocalDate.of(2026, 12, 1));
        var page = db.backfill.items(batch.batchId(), null, 2);
        assertThat(page.items()).hasSize(2);
        assertThat(db.backfill.items(batch.batchId(), page.nextCursor(), 2).items()).hasSize(1);
        assertCode(() -> db.backfill.items(404L, null, 10), MasterChangeErrorCode.BACKFILL_BATCH_NOT_FOUND);

        // 不在范围内的变更一条也不生成
        MasterChange none = changeIn(MasterChangeStatus.PENDING_EFFECTIVE, MERGE, GRADE);
        assertThat(db.backfill.itemsOfChange(none.changeId())).isEmpty();
    }

    @Test
    void 批次已经开始执行的不再往里挂_周期按参数() {
        MasterChange first = changeIn(MasterChangeStatus.PENDING_EFFECTIVE, ALIAS);
        long batchId = db.backfill.itemsOfChange(first.changeId()).get(0).batchId();
        // 批次的执行在 T-M4-10；这里直接改状态，摆出“已经在执行”的局面
        db.biz.update("UPDATE " + db.itName("norm_backfill_batch") + " SET status = 'RUNNING' WHERE batch_id = ?",
                batchId);
        MasterChange second = changeIn(MasterChangeStatus.PENDING_EFFECTIVE, ALIAS);
        NormBackfillBatch next = db.backfill.batch(db.backfill.itemsOfChange(second.changeId()).get(0).batchId());
        assertThat(next.effectiveDate()).isEqualTo(LocalDate.of(2027, 1, 1));
        assertThat(next.status()).isEqualTo(NormBackfillBatchStatus.PENDING);

        db.param(PlatformParams.DISCLOSURE_BACKFILL_FREQUENCY, "QUARTERLY");
        db.param(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH, "12");
        assertThat(db.backfill.overview().nextEffectiveDate()).isEqualTo(LocalDate.of(2027, 1, 1));
        assertThat(db.backfill.overview().minBackfillBatch()).isEqualTo(12);
        db.today(LocalDate.of(2027, 1, 1));
        assertThat(db.backfill.overview().nextEffectiveDate()).isEqualTo(LocalDate.of(2027, 4, 1));
    }

    @Test
    void 周期是每旬_下一个回补生效日是下一个旬首日_待回补项挂到不早于变更生效日期的那个旬首日() {
        // 需求文档 V0.14 的默认值：每旬 1 次（每月 1 日、11 日、21 日），最小回补批量 5
        db.param(PlatformParams.DISCLOSURE_BACKFILL_FREQUENCY,
                PlatformParams.DISCLOSURE_BACKFILL_FREQUENCY.defaultValue());
        db.param(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH,
                PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH.defaultValue());
        try {
            Overview overview = db.backfill.overview();
            assertThat(overview.frequency()).isEqualTo("TEN_DAY");
            assertThat(overview.nextEffectiveDate()).isEqualTo(LocalDate.of(2026, 11, 21));
            assertThat(overview.minBackfillBatch()).isEqualTo(5);
            assertThat(overview.k()).isEqualTo(5);

            // 变更 11 月 25 日才生效：赶不上 21 日那一批，挂到 12 月 1 日
            MasterChange change = changeIn(MasterChangeStatus.PENDING_EFFECTIVE, ALIAS);
            NormBackfillBatch batch = db.backfill.batch(db.backfill.itemsOfChange(change.changeId()).get(0).batchId());
            assertThat(batch.effectiveDate()).isEqualTo(LocalDate.of(2026, 12, 1));

            db.today(LocalDate.of(2026, 12, 1));
            assertThat(db.backfill.overview().nextEffectiveDate()).isEqualTo(LocalDate.of(2026, 12, 11));
            db.today(LocalDate.of(2026, 12, 21));
            assertThat(db.backfill.overview().nextEffectiveDate()).isEqualTo(LocalDate.of(2027, 1, 1));
        } finally {
            db.param(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH, "10");
        }
    }

    // ---------------------------------------------------------------- 字典版本号、列表

    @Test
    void 九种字典都有版本号_生效一张涉及几种就各加一_和调用方手里的比得出新旧() {
        assertThat(db.dictVersions.all()).hasSize(9).allSatisfy((type, version) -> {
            assertThat(version.seq()).isEqualTo(1);
            assertThat(version.label()).isEqualTo("2026.11.01");
        });
        assertThat(db.dictVersions.changedSince(DictType.CATEGORY, "2026.11.01")).isFalse();
        assertThat(db.dictVersions.changedSince(DictType.CATEGORY, null)).isTrue();

        MasterChange change = changeIn(MasterChangeStatus.EFFECTIVE, GRADE,
                op(ChangeOpKind.PRODUCT_UPDATE, Map.of("productId", 700501, "name", "焊接钢管")));
        assertThat(db.dictVersions.all().entrySet().stream().filter(entry -> entry.getValue().seq() == 2)
                .map(Map.Entry::getKey)).containsExactlyInAnyOrder(DictType.MATERIAL, DictType.CATEGORY,
                        DictType.UNITS, DictType.DIMENSION_TEMPLATES);
        assertThat(db.dictVersions.current(DictType.MATERIAL).changeRef()).isEqualTo(change.changeNo());
        assertThat(db.dictVersions.changedSince(DictType.MATERIAL, "2026.11.01")).isTrue();
        assertThat(db.dictVersions.changedSince(DictType.MATERIAL, " 2026.11.02 ")).isFalse();
        assertThat(db.dictVersions.changedSince(DictType.REGION, "2026.11.01")).isFalse();

        db.today(LocalDate.of(2026, 12, 3));
        MasterChange december = draft(GRADE);
        db.service.assess(december.changeId(), DRAFTER);
        db.service.submit(december.changeId(), submitOn(LocalDate.of(2026, 12, 3)), DRAFTER);
        as(REVIEWER, () -> db.service.approve(december.changeId(), null, REVIEWER));
        assertThat(db.activator.activateDue()).isEqualTo(1);
        assertThat(db.dictVersions.current(DictType.MATERIAL).label()).as("换了月份从 01 起").isEqualTo("2026.12.01");
        assertThat(db.dictVersions.history(DictType.MATERIAL, 2)).extracting(DictVersion::seq).containsExactly(3L, 2L);
    }

    @Test
    void 列表从新到旧_可以按状态筛_翻页接得上_不带操作清单和影响评估() {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ids.add(changeIn(i % 2 == 0 ? MasterChangeStatus.IN_REVIEW : MasterChangeStatus.DRAFT).changeId());
        }
        var first = db.service.page(null, null, 2);
        assertThat(first.items()).extracting(MasterChange::changeId).containsExactly(ids.get(4), ids.get(3));
        assertThat(first.items().get(0).ops()).isNull();
        assertThat(first.items().get(0).impact()).isNull();
        var second = db.service.page(null, first.nextCursor(), 2);
        assertThat(second.items()).extracting(MasterChange::changeId).containsExactly(ids.get(2), ids.get(1));
        var last = db.service.page(null, second.nextCursor(), 2);
        assertThat(last.items()).extracting(MasterChange::changeId).containsExactly(ids.get(0));
        assertThat(last.hasMore()).isFalse();

        var inReview = db.service.page(MasterChangeStatus.IN_REVIEW, null, 2);
        assertThat(inReview.items()).extracting(MasterChange::changeId).containsExactly(ids.get(4), ids.get(2));
        assertThat(db.service.page(MasterChangeStatus.IN_REVIEW, inReview.nextCursor(), 2).items())
                .extracting(MasterChange::changeId).containsExactly(ids.get(0));
        assertThat(db.service.page(MasterChangeStatus.EFFECTIVE, null, 10).items()).isEmpty();
    }
}
