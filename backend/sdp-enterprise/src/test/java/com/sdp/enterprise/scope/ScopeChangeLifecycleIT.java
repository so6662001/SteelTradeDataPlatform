package com.sdp.enterprise.scope;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.platform;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static com.sdp.enterprise.scope.ScopeFixture.FIRST_REVIEWER;
import static com.sdp.enterprise.scope.ScopeFixture.NS;
import static com.sdp.enterprise.scope.ScopeFixture.PIPE;
import static com.sdp.enterprise.scope.ScopeFixture.PLATE;
import static com.sdp.enterprise.scope.ScopeFixture.SECOND_REVIEWER;
import static com.sdp.enterprise.scope.ScopeFixture.STEEL;
import static com.sdp.enterprise.scope.ScopeFixture.call;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Role;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.enterprise.qualification.ApplicationStatus;
import com.sdp.enterprise.qualification.ApplicationType;
import com.sdp.enterprise.qualification.FirstReviewCommand;
import com.sdp.enterprise.qualification.MillQualification;
import com.sdp.enterprise.qualification.QualificationApplication;
import com.sdp.enterprise.qualification.QualificationErrorCode;
import com.sdp.enterprise.qualification.QualificationStatus;
import com.sdp.enterprise.qualification.RegisteredCategory;
import com.sdp.enterprise.qualification.ReviewResult;
import com.sdp.enterprise.qualification.SuspendReason;
import com.sdp.enterprise.scope.ScopeChangeViews.AddCategory;
import com.sdp.enterprise.scope.ScopeChangeViews.AddMaterial;
import com.sdp.enterprise.scope.ScopeChangeViews.ChangeDetail;
import com.sdp.enterprise.scope.ScopeChangeViews.ChangeView;
import com.sdp.enterprise.scope.ScopeChangeViews.ImpactPreview;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeChangeStore.OpenCategory;
import com.sdp.enterprise.scope.persistence.biz.ScopeTables;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

/**
 * 可见范围变更单的每一步（SM-02、FL-15），连真的 TiDB（it_scp_life_ 临时表），用业务后台服务的账号：
 * 增加、减少走到已执行，撤回、驳回，每个不允许的操作，并发，留痕和通知，以及执行以后
 * {@link com.sdp.enterprise.qualification.QualificationScopeQueries} 读到的范围跟着变。
 */
class ScopeChangeLifecycleIT {

    private static ScopeItDb db;
    private static ScopeFixture fx;

    @BeforeAll
    static void createTables() {
        db = ScopeItDb.create("it_scp_life_");
        fx = new ScopeFixture(db);
    }

    @AfterAll
    static void dropTables() {
        if (db != null) {
            db.close();
        }
    }

    /**
     * 每个用例从空的变更单表开始：全类共用一套表和一个时钟，前面的用例留下的待生效变更单
     * （并发复核那一个留不留、留哪一张是不定的）会在后面的用例拨时钟以后被执行掉，把“执行了几张”数错。
     */
    @BeforeEach
    void emptyChangeTables() {
        ScopeTables tables = db.scopeTables();
        for (String table : List.of(tables.change(), tables.category(), tables.record(), tables.outRequest())) {
            db.admin().update("DELETE FROM " + table);
        }
    }

    @BeforeEach
    void clear() {
        fx.notifications.clear();
        fx.audit.clear();
        fx.events.clear();
        fx.impacts.set(ScopeImpactLookup.UNAVAILABLE);
    }

    /** 可见范围变更做成了的留痕（每次操作先有“已开始”的一行，这里只看成功的那一行）。 */
    private List<InMemoryAuditLogger.Row> audited() {
        return fx.audit.of(AuditAction.VISIBLE_SCOPE_CHANGE).stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS).toList();
    }

    // ---------------------------------------------------------------- 增加

    @Test
    void 增加_提交以后待资格审核_生成资格变更的申请_范围不变() {
        long ent = fx.approved(STEEL);
        clear();
        ChangeView view = fx.add(ent, PIPE);

        ScopeChange change = view.change();
        assertThat(change.status()).isEqualTo(ScopeChangeStatus.PENDING_QUALIFICATION);
        assertThat(change.type()).isEqualTo(ScopeChangeType.ADD);
        assertThat(change.origin()).isEqualTo(ScopeChangeOrigin.MILL);
        assertThat(change.buyerId()).isEqualTo(fx.buyerIdOf(ent));
        assertThat(change.enterpriseId()).isEqualTo(ent);
        assertThat(change.qualificationId()).isEqualTo(fx.qualification(ent).qualificationId());
        assertThat(change.changeNo()).startsWith("SC-" + fx.today().format(DateTimeFormatter.BASIC_ISO_DATE) + "-");
        assertThat(change.effectiveDate()).isNull();
        assertThat(change.reason()).isEqualTo("新产线投产");
        assertThat(view.impact()).as("增加的没有受影响的内容").isNull();
        assertThat(view.withdrawable()).as("待资格审核的不能撤回").isFalse();
        assertThat(view.categories()).hasSize(1);
        assertThat(view.categories().get(0).categoryCode()).isEqualTo(PIPE);
        assertThat(view.categories().get(0).categoryName()).isEqualTo("管材");
        assertThat(view.categories().get(0).productIds()).containsExactly(700501L);
        assertThat(view.categories().get(0).productNames()).containsExactly("焊管");
        assertThat(fx.change(change.changeId())).isEqualTo(change);

        // 同时生成的资格变更申请：待初审，只带要增加的大类
        QualificationApplication application = fx.application(change.applicationId());
        assertThat(application.type()).isEqualTo(ApplicationType.CHANGE);
        assertThat(application.status()).isEqualTo(ApplicationStatus.PENDING_FIRST);
        assertThat(application.applicationNo()).isEqualTo(change.applicationNo());
        assertThat(fx.detail(application.applicationId()).view().categories())
                .extracting(c -> c.categoryCode()).containsExactly(PIPE);

        // 资格和范围都没有动；资格的“最近一份申请”还是原来那份
        MillQualification qualification = fx.qualification(ent);
        assertThat(qualification.status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(qualification.currentApplicationId()).isNotEqualTo(application.applicationId());
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL);

        // 留痕：厂家自己的操作不填被操作的企业；通知运营有新的资格初审
        List<InMemoryAuditLogger.Row> rows = audited();
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).event().objectType()).isEqualTo("SCOPE_CHANGE");
        assertThat(rows.get(0).event().objectId()).isEqualTo(String.valueOf(change.changeId()));
        assertThat(rows.get(0).event().targetEnterpriseId()).isNull();
        assertThat(fx.captured.last().after()).containsEntry("变更单状态", "PENDING_QUALIFICATION")
                .containsEntry("资格品类", PIPE);
        assertThat(items(NotifyEvent.OP_PENDING_REVIEW)).containsExactly("资格初审");

        List<ScopeChangeRecord> records = fx.changeStore.recordsOf(change.changeId(), 10);
        assertThat(records).hasSize(1);
        assertThat(records.get(0).action()).isEqualTo(ScopeChangeAction.SUBMIT);
        assertThat(records.get(0).toStatus()).isEqualTo(ScopeChangeStatus.PENDING_QUALIFICATION);
        assertThat(records.get(0).actor()).isEqualTo(ScopeChangeActor.ENTERPRISE_ADMIN);
    }

    @Test
    void 增加_资格审核通过到待复核_复核通过到待生效_到生效日执行_范围里才有新大类() {
        long ent = fx.approved(STEEL);
        LocalDate validTo = fx.qualification(ent).validTo();
        ChangeView added = fx.add(ent, PIPE);
        long changeId = added.change().changeId();
        long applicationId = added.change().applicationId();

        // 初审通过：变更单不动
        fx.firstPass(applicationId);
        assertThat(fx.change(changeId).status()).isEqualTo(ScopeChangeStatus.PENDING_QUALIFICATION);
        clear();
        // 复核通过：变更单到待复核；资格本身不动（状态、有效期、登记的大类、最近一份申请）
        fx.secondPass(applicationId);
        assertThat(fx.application(applicationId).status()).isEqualTo(ApplicationStatus.APPROVED);
        assertThat(fx.change(changeId).status()).isEqualTo(ScopeChangeStatus.PENDING_REVIEW);
        assertThat(fx.change(changeId).statusVersion()).isEqualTo(2);
        MillQualification untouched = fx.qualification(ent);
        assertThat(untouched.status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(untouched.validTo()).isEqualTo(validTo);
        assertThat(untouched.currentApplicationId()).isNotEqualTo(applicationId);
        assertThat(activeCodes(ent)).containsExactly(STEEL);
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL);
        assertThat(items(NotifyEvent.OP_PENDING_REVIEW)).containsExactly("范围变更复核");
        assertThat(fx.changeStore.recordsOf(changeId, 10).get(0).action())
                .isEqualTo(ScopeChangeAction.QUALIFICATION_PASS);

        // 运营 502 复核通过，生效日定在明天
        clear();
        LocalDate tomorrow = fx.today().plusDays(1);
        ChangeView approved = fx.approve(changeId, tomorrow);
        assertThat(approved.change().status()).isEqualTo(ScopeChangeStatus.PENDING_EFFECTIVE);
        assertThat(approved.change().effectiveDate()).isEqualTo(tomorrow);
        assertThat(approved.change().reviewerId()).isEqualTo(SECOND_REVIEWER);
        assertThat(fx.scopeCodes(ent)).as("没到生效日").containsExactly(STEEL);
        List<NotificationRequest> progress = fx.notifications.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS);
        assertThat(progress).hasSize(1);
        assertThat(progress.get(0).enterpriseId()).isEqualTo(ent);
        assertThat(progress.get(0).variables()).containsEntry("status", "已复核");
        InMemoryAuditLogger.Row review = audited().get(0);
        assertThat(review.event().targetEnterpriseId()).as("运营动厂家的变更单，填被操作的企业").isEqualTo(ent);
        assertThat(fx.captured.last().before()).containsEntry("变更单状态", "PENDING_REVIEW");
        assertThat(fx.captured.last().after()).containsEntry("变更单状态", "PENDING_EFFECTIVE")
                .containsEntry("生效日", tomorrow.toString());

        // 没到生效日：调度任务不执行
        assertThat(fx.executor.executeDue()).isZero();
        assertThat(fx.executor.executeIfDue(changeId)).isFalse();
        assertThat(fx.change(changeId).status()).isEqualTo(ScopeChangeStatus.PENDING_EFFECTIVE);
        assertThat(fx.events).isEmpty();

        // 到了生效日
        clear();
        fx.clock.advance(Duration.ofDays(1));
        assertThat(fx.executor.executeDue()).isEqualTo(1);
        ScopeChange executed = fx.change(changeId);
        assertThat(executed.status()).isEqualTo(ScopeChangeStatus.EXECUTED);
        assertThat(executed.executedAt()).isEqualTo(fx.now());
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL, PIPE);
        assertThat(fx.scope.categoryCodesOfEnterprise(ent)).containsExactly(STEEL, PIPE);
        RegisteredCategory pipe = registered(ent, PIPE);
        assertThat(pipe.active()).isTrue();
        assertThat(pipe.validFrom()).isEqualTo(tomorrow);
        assertThat(pipe.validTo()).as("跟着资格现在的有效期").isEqualTo(validTo);
        assertThat(pipe.sourceApplicationId()).isEqualTo(applicationId);
        assertThat(pipe.productIds()).containsExactly(700501L);
        assertThat(fx.changeStore.openCategories(List.of(ent))).isEmpty();

        // 领域事件、通知、留痕（记在调度任务名下，填被操作的企业）、操作记录
        assertThat(fx.events).hasSize(1);
        VisibleScopeChanged event = fx.events.get(0);
        assertThat(event.buyerId()).isEqualTo(fx.buyerIdOf(ent));
        assertThat(event.enterpriseId()).isEqualTo(ent);
        assertThat(event.changeId()).isEqualTo(changeId);
        assertThat(event.type()).isEqualTo(ScopeChangeType.ADD);
        assertThat(event.reduced()).isFalse();
        assertThat(event.categoryCodes()).containsExactly(PIPE);
        assertThat(event.effectiveDate()).isEqualTo(tomorrow);
        assertThat(event.scopeAfter()).containsExactly(STEEL, PIPE);
        List<NotificationRequest> effective = fx.notifications.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS);
        assertThat(effective).hasSize(1);
        assertThat(effective.get(0).enterpriseId()).isEqualTo(ent);
        assertThat(effective.get(0).variables()).containsEntry("status", "已生效");
        InMemoryAuditLogger.Row run = audited().get(0);
        assertThat(run.actor().type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(run.event().targetEnterpriseId()).isEqualTo(ent);
        assertThat(fx.captured.last().before()).containsEntry("登记的资格品类", STEEL);
        assertThat(fx.captured.last().after()).containsEntry("变更单状态", "EXECUTED")
                .containsEntry("登记的资格品类", STEEL + "," + PIPE);
        ScopeChangeRecord last = fx.changeStore.recordsOf(changeId, 10).get(0);
        assertThat(last.action()).isEqualTo(ScopeChangeAction.EXECUTE);
        assertThat(last.actor()).isEqualTo(ScopeChangeActor.SCHEDULER);
        assertThat(last.operatorId()).isNull();
        assertThat(last.operatorName()).isEqualTo("系统");

        // 再跑一遍什么都不做
        clear();
        assertThat(fx.executor.executeDue()).isZero();
        assertThat(fx.events).isEmpty();
        assertThat(fx.notifications.published()).isEmpty();
    }

    @Test
    void 增加_复核通过时不给生效日就是当天_当场执行() {
        long ent = fx.approved(STEEL);
        ChangeView added = fx.add(ent, NS);
        fx.passQualification(added);
        clear();
        ChangeView done = fx.approve(added.change().changeId(), null);
        assertThat(done.change().status()).isEqualTo(ScopeChangeStatus.EXECUTED);
        assertThat(done.change().effectiveDate()).isEqualTo(fx.today());
        assertThat(fx.scopeCodes(ent)).containsExactly(NS, STEEL);
        assertThat(fx.qualification(ent).hasNonSteel()).as("资格上有没有非钢材跟着登记的大类走").isTrue();
        assertThat(fx.events).hasSize(1);
        // 留痕两行：复核是运营 502，执行是调度任务
        List<InMemoryAuditLogger.Row> rows = audited();
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).actor().userId()).isEqualTo(SECOND_REVIEWER);
        assertThat(rows.get(1).actor().type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(fx.notifications.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS))
                .extracting(request -> request.variables().get("status")).containsExactly("已复核", "已生效");
    }

    @Test
    void 增加_资格初审驳回_变更单已驳回_带上审核的依据_可以重新申请() {
        long ent = fx.approved(STEEL);
        ChangeView added = fx.add(ent, PIPE);
        long changeId = added.change().changeId();
        fx.firstReview(added.change().applicationId(),
                new FirstReviewCommand(ReviewResult.REJECT, "自产证明看不清", null, null, null, null, null, null));

        ScopeChange rejected = fx.change(changeId);
        assertThat(rejected.status()).isEqualTo(ScopeChangeStatus.REJECTED);
        assertThat(rejected.reviewNote()).isEqualTo("自产证明看不清");
        assertThat(fx.changeStore.openCategories(List.of(ent))).isEmpty();
        ScopeChangeRecord record = fx.changeStore.recordsOf(changeId, 10).get(0);
        assertThat(record.action()).isEqualTo(ScopeChangeAction.QUALIFICATION_REJECT);
        assertThat(record.operatorId()).isEqualTo(FIRST_REVIEWER);
        assertThat(fx.qualification(ent).status()).as("资格不受影响").isEqualTo(QualificationStatus.APPROVED);
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL);
        // 已驳回的不能再复核、不能撤回
        as(operator(SECOND_REVIEWER), () -> assertError(() -> fx.service.review(changeId, true, fx.today(), null),
                ScopeChangeErrorCode.SCOPE_CHANGE_TRANSITION_NOT_ALLOWED));
        as(upstreamAdmin(ent), () -> assertError(() -> fx.service.withdrawByMill(changeId),
                ScopeChangeErrorCode.SCOPE_CHANGE_TRANSITION_NOT_ALLOWED));
        // 可以重新申请同一个大类
        assertThat(fx.add(ent, PIPE).change().status()).isEqualTo(ScopeChangeStatus.PENDING_QUALIFICATION);
    }

    @Test
    void 增加_资格复核驳回_变更单已驳回_资格变更不能要求补充() {
        long ent = fx.approved(STEEL);
        ChangeView added = fx.add(ent, PIPE);
        long applicationId = added.change().applicationId();
        // 资格变更的申请不能要求补充
        assertError(() -> fx.firstReview(applicationId,
                new FirstReviewCommand(ReviewResult.SUPPLEMENT, "还差一份", null, null, null, null, null, null)),
                QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
        assertThat(fx.application(applicationId).status()).isEqualTo(ApplicationStatus.PENDING_FIRST);
        assertThat(fx.change(added.change().changeId()).status()).isEqualTo(ScopeChangeStatus.PENDING_QUALIFICATION);

        fx.firstPass(applicationId);
        fx.secondReview(applicationId, ReviewResult.REJECT, "产能证明与申报不符");
        assertThat(fx.application(applicationId).status()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(fx.change(added.change().changeId()).status()).isEqualTo(ScopeChangeStatus.REJECTED);
        assertThat(fx.change(added.change().changeId()).reviewNote()).isEqualTo("产能证明与申报不符");
        assertThat(fx.qualification(ent).status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(activeCodes(ent)).containsExactly(STEEL);
    }

    @Test
    void 增加_资格审核只登记一部分大类_变更单上只留登记的_不登记的可以再申请() {
        long ent = fx.approved(STEEL);
        ChangeView added = fx.add(ent, PIPE, PLATE);
        long changeId = added.change().changeId();
        long applicationId = added.change().applicationId();
        fx.firstReview(applicationId, fx.command(applicationId, ReviewResult.PASS, null, List.of(PLATE)));
        fx.secondPass(applicationId);

        assertThat(fx.change(changeId).status()).isEqualTo(ScopeChangeStatus.PENDING_REVIEW);
        assertThat(fx.changeStore.categoriesOf(changeId)).extracting(ScopeChangeCategory::categoryCode)
                .containsExactly(PIPE);
        assertThat(fx.changeStore.openCategories(List.of(ent))).extracting(OpenCategory::categoryCode)
                .containsExactly(PIPE);
        // 没有登记的中厚板可以另外再申请；还在办的管材不行
        long proof = fx.upload(ent);
        as(upstreamAdmin(ent), () -> assertError(() -> fx.service.submitAdd(
                List.of(new AddCategory(PIPE, List.of(700501L))),
                List.of(new AddMaterial(proof, ScopeFixture.ITEM_STEEL, PIPE)), null, true),
                ScopeChangeErrorCode.SCOPE_CHANGE_ALREADY_OPEN));
        assertThat(fx.add(ent, PLATE).change().status()).isEqualTo(ScopeChangeStatus.PENDING_QUALIFICATION);

        fx.approve(changeId, fx.today());
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL, PIPE);
    }

    @Test
    void 增加_资格审核一个都不登记_复核通不过_变更单还在待资格审核() {
        long ent = fx.approved(STEEL);
        ChangeView added = fx.add(ent, PIPE);
        long applicationId = added.change().applicationId();
        assertError(() -> {
            fx.firstReview(applicationId, fx.command(applicationId, ReviewResult.PASS, null, List.of(PIPE)));
            fx.secondPass(applicationId);
        }, QualificationErrorCode.QUALIFICATION_REVIEW_INCOMPLETE);
        assertThat(fx.change(added.change().changeId()).status()).isEqualTo(ScopeChangeStatus.PENDING_QUALIFICATION);
    }

    @Test
    void 增加_每一条不能提交的情况() {
        long ent = fx.approved(STEEL, PIPE);
        long proof = fx.upload(ent);
        long license = fx.upload(ent);
        // 没有勾选承诺
        as(upstreamAdmin(ent), () -> assertError(() -> fx.service.submitAdd(
                List.of(new AddCategory(PLATE, List.of(700301L))),
                List.of(new AddMaterial(proof, ScopeFixture.ITEM_STEEL, PLATE)), null, false),
                QualificationErrorCode.QUALIFICATION_COMMITMENT_REQUIRED));
        // 已经登记着的
        assertError(() -> fx.add(ent, PIPE), ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_REGISTERED);
        // 没有交自产证明
        as(upstreamAdmin(ent), () -> assertError(() -> fx.service.submitAdd(
                List.of(new AddCategory(PLATE, List.of(700301L))), List.of(), null, true),
                QualificationErrorCode.QUALIFICATION_MATERIAL_MISSING));
        // 交了不分大类的材料（营业执照）：增加大类只收各大类的自产证明
        as(upstreamAdmin(ent), () -> assertError(() -> fx.service.submitAdd(
                List.of(new AddCategory(PLATE, List.of(700301L))),
                List.of(new AddMaterial(proof, ScopeFixture.ITEM_STEEL, PLATE),
                        new AddMaterial(license, ScopeFixture.ITEM_LICENSE, null)), null, true),
                QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID));
        // 品类树里没有的大类、不是这个大类的品名
        as(upstreamAdmin(ent), () -> assertError(() -> fx.service.submitAdd(
                List.of(new AddCategory("NO_SUCH", List.of(1L))), List.of(), null, true),
                QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID));
        as(upstreamAdmin(ent), () -> assertError(() -> fx.service.submitAdd(
                List.of(new AddCategory(PLATE, List.of(700501L))),
                List.of(new AddMaterial(proof, ScopeFixture.ITEM_STEEL, PLATE)), null, true),
                QualificationErrorCode.QUALIFICATION_PRODUCT_INVALID));
        // 一个大类都没有选
        as(upstreamAdmin(ent), () -> assertError(() -> fx.service.submitAdd(List.of(), List.of(), null, true),
                QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID));
        // 这些都没有留下变更单和申请
        assertThat(call(upstreamAdmin(ent), fx.service::mine)).isEmpty();

        // 没有厂家资格的企业、资格被暂停的企业
        as(upstreamAdmin(9_634_990L), () -> assertError(() -> fx.service.submitAdd(
                List.of(new AddCategory(PLATE, List.of(700301L))), List.of(), null, true),
                ScopeChangeErrorCode.SCOPE_CHANGE_QUALIFICATION_NOT_FOUND));
        suspend(ent);
        assertError(() -> fx.add(ent, PLATE), ScopeChangeErrorCode.SCOPE_CHANGE_QUALIFICATION_NOT_EFFECTIVE);
        assertError(() -> fx.reduce(ent, PIPE), ScopeChangeErrorCode.SCOPE_CHANGE_QUALIFICATION_NOT_EFFECTIVE);
    }

    @Test
    void 增加_资格审核期间资格被暂停_复核通不过_变更单不动() {
        long ent = fx.approved(STEEL);
        ChangeView added = fx.add(ent, PIPE);
        long applicationId = added.change().applicationId();
        fx.firstPass(applicationId);
        suspend(ent);
        assertError(() -> fx.secondPass(applicationId), QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
        assertThat(fx.application(applicationId).status()).isEqualTo(ApplicationStatus.PENDING_SECOND);
        assertThat(fx.change(added.change().changeId()).status()).isEqualTo(ScopeChangeStatus.PENDING_QUALIFICATION);
    }

    // ---------------------------------------------------------------- 减少

    @Test
    void 减少_厂家先看受影响的内容再提交_待复核_复核定生效日_到生效日执行_范围里没有了() {
        long ent = fx.approved(STEEL, PIPE, NS);
        long applicationId = fx.qualification(ent).currentApplicationId();
        fx.impacts.set((buyerId, enterpriseId, codes) -> {
            assertThat(buyerId).isEqualTo(fx.buyerIdOf(ent));
            assertThat(enterpriseId).isEqualTo(ent);
            return Map.of(PIPE, new ScopeImpact(3, 2, 1, 4));
        });
        clear();
        fx.impacts.set((buyerId, enterpriseId, codes) -> Map.of(PIPE, new ScopeImpact(3, 2, 1, 4)));

        // 预览：只算不存
        ImpactPreview preview = call(upstreamAdmin(ent), () -> fx.service.previewReduce(List.of(PIPE)));
        assertThat(preview.total()).isEqualTo(new ScopeImpact(3, 2, 1, 4));
        assertThat(preview.categories()).hasSize(1);
        assertThat(preview.categories().get(0).impact()).isEqualTo(new ScopeImpact(3, 2, 1, 4));
        assertThat(preview.categories().get(0).categoryName()).isEqualTo("管材");
        assertThat(call(upstreamAdmin(ent), fx.service::mine)).isEmpty();
        assertThat(fx.audit.rows()).isEmpty();

        // 没有确认受影响的内容不能提交
        as(upstreamAdmin(ent), () -> assertError(() -> fx.service.submitReduce(List.of(PIPE), "停产", false),
                ScopeChangeErrorCode.SCOPE_CHANGE_IMPACT_NOT_CONFIRMED));
        assertThat(call(upstreamAdmin(ent), fx.service::mine)).isEmpty();

        ChangeView submitted = fx.reduce(ent, PIPE);
        long changeId = submitted.change().changeId();
        assertThat(submitted.change().status()).isEqualTo(ScopeChangeStatus.PENDING_REVIEW);
        assertThat(submitted.change().type()).isEqualTo(ScopeChangeType.REDUCE);
        assertThat(submitted.change().origin()).isEqualTo(ScopeChangeOrigin.MILL);
        assertThat(submitted.change().effectiveDate()).as("厂家不填生效日，复核时定").isNull();
        assertThat(submitted.change().impactAvailable()).isTrue();
        assertThat(submitted.change().applicationId()).isNull();
        assertThat(submitted.impact()).isEqualTo(new ScopeImpact(3, 2, 1, 4));
        assertThat(submitted.withdrawable()).isTrue();
        assertThat(fx.changeStore.categoriesOf(changeId).get(0).impact()).as("发起时的数存在变更单上")
                .isEqualTo(new ScopeImpact(3, 2, 1, 4));
        assertThat(fx.changeStore.categoriesOf(changeId).get(0).productIds()).containsExactly(700501L);
        assertThat(fx.scopeCodes(ent)).as("生效以前按原来的范围").containsExactly(NS, STEEL, PIPE);
        assertThat(items(NotifyEvent.OP_PENDING_REVIEW)).containsExactly("范围变更复核");
        assertThat(audited().get(0).event().targetEnterpriseId()).isNull();
        assertThat(audited().get(0).event().reason()).isEqualTo("产线已停产");

        // 厂家没有填生效日，复核通过时必须定
        as(operator(SECOND_REVIEWER), () -> assertError(() -> fx.service.review(changeId, true, null, null),
                ScopeChangeErrorCode.SCOPE_CHANGE_EFFECTIVE_DATE_INVALID));
        as(operator(SECOND_REVIEWER), () -> assertError(
                () -> fx.service.review(changeId, true, fx.today().minusDays(1), null),
                ScopeChangeErrorCode.SCOPE_CHANGE_EFFECTIVE_DATE_INVALID));
        assertThat(fx.change(changeId).status()).isEqualTo(ScopeChangeStatus.PENDING_REVIEW);

        LocalDate effective = fx.today().plusDays(7);
        ChangeView approved = fx.approve(changeId, effective);
        assertThat(approved.change().status()).isEqualTo(ScopeChangeStatus.PENDING_EFFECTIVE);
        // 待生效的不能撤回、不能再复核
        as(upstreamAdmin(ent), () -> assertError(() -> fx.service.withdrawByMill(changeId),
                ScopeChangeErrorCode.SCOPE_CHANGE_TRANSITION_NOT_ALLOWED));
        as(operator(FIRST_REVIEWER), () -> assertError(() -> fx.service.review(changeId, false, null, "不同意"),
                ScopeChangeErrorCode.SCOPE_CHANGE_TRANSITION_NOT_ALLOWED));

        fx.clock.advance(Duration.ofDays(6));
        assertThat(fx.executor.executeDue()).as("差一天").isZero();
        assertThat(fx.scopeCodes(ent)).containsExactly(NS, STEEL, PIPE);
        clear();
        fx.clock.advance(Duration.ofDays(1));
        assertThat(fx.executor.executeDue()).isEqualTo(1);

        assertThat(fx.change(changeId).status()).isEqualTo(ScopeChangeStatus.EXECUTED);
        assertThat(fx.scopeCodes(ent)).containsExactly(NS, STEEL);
        assertThat(fx.scope.categoryCodesOfEnterprise(ent)).containsExactly(NS, STEEL);
        assertThat(fx.scope.enterprisesQualifiedFor(PIPE)).doesNotContain(ent);
        RegisteredCategory pipe = registered(ent, PIPE);
        assertThat(pipe.active()).isFalse();
        assertThat(pipe.sourceApplicationId()).as("最近一次登记它的申请照原样留着").isEqualTo(applicationId);
        assertThat(fx.qualification(ent).hasSteel()).isTrue();
        assertThat(fx.events).hasSize(1);
        assertThat(fx.events.get(0).type()).isEqualTo(ScopeChangeType.REDUCE);
        assertThat(fx.events.get(0).reduced()).isTrue();
        assertThat(fx.events.get(0).categoryCodes()).containsExactly(PIPE);
        assertThat(fx.events.get(0).scopeAfter()).containsExactly(NS, STEEL);
        assertThat(fx.notifications.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS).get(0).variables())
                .containsEntry("status", "已生效");
        assertThat(fx.captured.last().after()).containsEntry("登记的资格品类", NS + "," + STEEL);
    }

    @Test
    void 减少_把钢材的大类都减掉_资格上有没有钢材跟着变() {
        long ent = fx.approved(STEEL, NS);
        assertThat(fx.qualification(ent).hasSteel()).isTrue();
        long version = fx.qualification(ent).statusVersion();
        ChangeView submitted = fx.reduce(ent, STEEL);
        fx.approve(submitted.change().changeId(), fx.today());
        MillQualification after = fx.qualification(ent);
        assertThat(after.hasSteel()).isFalse();
        assertThat(after.hasNonSteel()).isTrue();
        assertThat(after.status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(after.statusVersion()).isEqualTo(version + 1);
        assertThat(fx.scopeCodes(ent)).containsExactly(NS);
    }

    @Test
    void 减少_受影响的内容没有来源时如实记成没有来源_不是零() {
        long ent = fx.approved(STEEL, PIPE);
        ImpactPreview preview = call(upstreamAdmin(ent), () -> fx.service.previewReduce(List.of(PIPE)));
        assertThat(preview.total()).isEqualTo(ScopeImpact.UNKNOWN);
        assertThat(preview.total().available()).isFalse();
        ChangeView submitted = fx.reduce(ent, PIPE);
        assertThat(submitted.change().impactAvailable()).isFalse();
        assertThat(submitted.impact().poolEnterprises()).isNull();
        assertThat(db.admin().queryForMap("SELECT pool_enterprises, export_files, scheduled_tasks, query_plans FROM "
                + db.scopeTables().category() + " WHERE change_id = ?", submitted.change().changeId()).values())
                .containsOnlyNulls();
    }

    @Test
    void 减少_每一条不能提交的情况() {
        long ent = fx.approved(STEEL, PIPE);
        // 不是现在有效的资格大类、没有选、重复
        assertError(() -> fx.reduce(ent, PLATE), ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_NOT_ACTIVE);
        assertError(() -> fx.reduce(ent), ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_NOT_ACTIVE);
        assertError(() -> fx.reduce(ent, PIPE, PIPE), ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_NOT_ACTIVE);
        // 不能全部去掉
        assertError(() -> fx.reduce(ent, STEEL, PIPE), ScopeChangeErrorCode.SCOPE_CHANGE_REMOVES_ALL);
        as(upstreamAdmin(ent), () -> assertError(() -> fx.service.previewReduce(List.of(STEEL, PIPE)),
                ScopeChangeErrorCode.SCOPE_CHANGE_REMOVES_ALL));
        // 同一个大类已经有一张没有办完的
        long first = fx.reduce(ent, PIPE).change().changeId();
        assertError(() -> fx.reduce(ent, PIPE), ScopeChangeErrorCode.SCOPE_CHANGE_ALREADY_OPEN);
        assertError(() -> fx.initiate(ent, fx.today(), PIPE), ScopeChangeErrorCode.SCOPE_CHANGE_ALREADY_OPEN);
        // 管材已经在等移出，再减建筑钢材就一个不剩
        assertError(() -> fx.reduce(ent, STEEL), ScopeChangeErrorCode.SCOPE_CHANGE_REMOVES_ALL);
        // 第一张撤回以后又可以
        as(upstreamAdmin(ent), () -> fx.service.withdrawByMill(first));
        assertThat(fx.reduce(ent, STEEL).change().status()).isEqualTo(ScopeChangeStatus.PENDING_REVIEW);
        // 没有厂家资格
        as(operator(FIRST_REVIEWER), () -> assertError(
                () -> fx.service.initiateReduce(9_634_991L, List.of(PIPE), "原因", fx.today(), true),
                ScopeChangeErrorCode.SCOPE_CHANGE_QUALIFICATION_NOT_FOUND));
    }

    // ---------------------------------------------------------------- 运营发起、复核

    @Test
    void 运营发起减少_要写原因和生效日期并确认_留痕填被操作的企业_本人不能复核_另一人复核后到生效日当场执行() {
        long ent = fx.approved(STEEL, PIPE);
        clear();
        as(operator(FIRST_REVIEWER), () -> {
            assertError(() -> fx.service.initiateReduce(ent, List.of(PIPE), "  ", fx.today(), true),
                    ScopeChangeErrorCode.SCOPE_CHANGE_REASON_REQUIRED);
            assertError(() -> fx.service.initiateReduce(ent, List.of(PIPE), "该大类已停产", null, true),
                    ScopeChangeErrorCode.SCOPE_CHANGE_EFFECTIVE_DATE_INVALID);
            assertError(() -> fx.service.initiateReduce(ent, List.of(PIPE), "该大类已停产", fx.today().minusDays(1),
                    true), ScopeChangeErrorCode.SCOPE_CHANGE_EFFECTIVE_DATE_INVALID);
            assertError(() -> fx.service.initiateReduce(ent, List.of(PIPE), "该大类已停产", fx.today(), false),
                    ScopeChangeErrorCode.SCOPE_CHANGE_IMPACT_NOT_CONFIRMED);
        });
        assertThat(fx.changeStore.listOfEnterprise(ent, 10)).isEmpty();
        assertThat(call(operator(FIRST_REVIEWER), () -> fx.service.previewReduceFor(ent, List.of(PIPE))).categories())
                .hasSize(1);

        ChangeView initiated = fx.initiate(ent, fx.today(), PIPE);
        long changeId = initiated.change().changeId();
        assertThat(initiated.change().status()).isEqualTo(ScopeChangeStatus.PENDING_REVIEW);
        assertThat(initiated.change().origin()).isEqualTo(ScopeChangeOrigin.OPERATOR);
        assertThat(initiated.change().effectiveDate()).isEqualTo(fx.today());
        assertThat(initiated.change().submittedBy()).isEqualTo(FIRST_REVIEWER);
        InMemoryAuditLogger.Row row = audited().get(0);
        assertThat(row.event().targetEnterpriseId()).isEqualTo(ent);
        assertThat(row.event().reason()).isEqualTo("年度复核不通过");
        assertThat(items(NotifyEvent.OP_PENDING_REVIEW)).containsExactly("范围变更复核");
        assertThat(fx.changeStore.recordsOf(changeId, 10).get(0).actor()).isEqualTo(ScopeChangeActor.OPERATOR);

        // 列表里：发起人看到的是可以撤回、不能复核；另一个运营看到的是可以复核、不能撤回
        ChangeView own = call(operator(FIRST_REVIEWER), () -> fx.service.detail(changeId)).view();
        assertThat(own.reviewable()).isFalse();
        assertThat(own.withdrawable()).isTrue();
        ChangeView other = call(operator(SECOND_REVIEWER), () -> fx.service.detail(changeId)).view();
        assertThat(other.reviewable()).isTrue();
        assertThat(other.withdrawable()).isFalse();

        // 发起人不能自己复核（通过、驳回都不行）
        as(operator(FIRST_REVIEWER), () -> {
            assertError(() -> fx.service.review(changeId, true, null, null),
                    ScopeChangeErrorCode.SCOPE_CHANGE_REVIEWER_SAME);
            assertError(() -> fx.service.review(changeId, false, null, "不同意"),
                    ScopeChangeErrorCode.SCOPE_CHANGE_REVIEWER_SAME);
        });
        assertThat(fx.change(changeId).status()).isEqualTo(ScopeChangeStatus.PENDING_REVIEW);

        // 另一人复核通过，不改生效日：就是发起时填的今天，当场执行
        ChangeView done = fx.approve(changeId, null);
        assertThat(done.change().status()).isEqualTo(ScopeChangeStatus.EXECUTED);
        assertThat(done.change().effectiveDate()).isEqualTo(fx.today());
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL);
        ChangeDetail detail = call(operator(FIRST_REVIEWER), () -> fx.service.detail(changeId));
        assertThat(detail.records()).extracting(ScopeChangeRecord::action).containsExactly(ScopeChangeAction.SUBMIT,
                ScopeChangeAction.REVIEW_APPROVE, ScopeChangeAction.EXECUTE);
        assertThat(detail.view().reviewable()).isFalse();
        assertThat(detail.view().withdrawable()).isFalse();
    }

    @Test
    void 复核驳回_要写原因_变更单已驳回_资格不变_可以再发起() {
        long ent = fx.approved(STEEL, PIPE);
        long changeId = fx.reduce(ent, PIPE).change().changeId();
        as(operator(SECOND_REVIEWER), () -> assertError(() -> fx.service.review(changeId, false, null, " "),
                ScopeChangeErrorCode.SCOPE_CHANGE_REJECT_REASON_REQUIRED));
        clear();
        ChangeView rejected = call(operator(SECOND_REVIEWER),
                () -> fx.service.review(changeId, false, null, "停产证明不足"));
        assertThat(rejected.change().status()).isEqualTo(ScopeChangeStatus.REJECTED);
        assertThat(rejected.change().reviewNote()).isEqualTo("停产证明不足");
        assertThat(rejected.change().effectiveDate()).isNull();
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL, PIPE);
        assertThat(fx.notifications.published()).as("驳回没有对应的通知事件").isEmpty();
        assertThat(fx.captured.last().after()).containsEntry("变更单状态", "REJECTED");
        assertThat(audited().get(0).event().reason()).isEqualTo("停产证明不足");
        assertThat(fx.executor.executeIfDue(changeId)).isFalse();
        assertThat(fx.reduce(ent, PIPE).change().status()).isEqualTo(ScopeChangeStatus.PENDING_REVIEW);
    }

    // ---------------------------------------------------------------- 撤回

    @Test
    void 撤回_厂家撤回本企业发起的_资格不变_可以重新提交() {
        long ent = fx.approved(STEEL, PIPE);
        long changeId = fx.reduce(ent, PIPE).change().changeId();
        clear();
        ChangeView withdrawn = call(upstreamAdmin(ent), () -> fx.service.withdrawByMill(changeId));
        assertThat(withdrawn.change().status()).isEqualTo(ScopeChangeStatus.WITHDRAWN);
        assertThat(fx.changeStore.openCategories(List.of(ent))).isEmpty();
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL, PIPE);
        assertThat(audited().get(0).event().targetEnterpriseId()).isNull();
        assertThat(fx.changeStore.recordsOf(changeId, 10).get(0).action()).isEqualTo(ScopeChangeAction.WITHDRAW);
        // 已撤回的不能复核、不能再撤回、不会被执行
        as(operator(SECOND_REVIEWER), () -> assertError(() -> fx.service.review(changeId, true, fx.today(), null),
                ScopeChangeErrorCode.SCOPE_CHANGE_TRANSITION_NOT_ALLOWED));
        as(upstreamAdmin(ent), () -> assertError(() -> fx.service.withdrawByMill(changeId),
                ScopeChangeErrorCode.SCOPE_CHANGE_TRANSITION_NOT_ALLOWED));
        assertThat(fx.executor.executeIfDue(changeId)).isFalse();
        assertThat(fx.reduce(ent, PIPE).change().status()).isEqualTo(ScopeChangeStatus.PENDING_REVIEW);
    }

    @Test
    void 撤回_只有发起的一方_别家企业看不到_运营发起的厂家不能撤_别的运营不能撤() {
        long ent = fx.approved(STEEL, PIPE);
        long other = fx.approved(STEEL, PIPE);
        long byMill = fx.reduce(ent, PIPE).change().changeId();
        long byOperator = fx.initiate(other, fx.today().plusDays(3), PIPE).change().changeId();

        // 别家企业的变更单：当作不存在
        as(upstreamAdmin(other), () -> assertError(() -> fx.service.withdrawByMill(byMill),
                ScopeChangeErrorCode.SCOPE_CHANGE_NOT_FOUND));
        // 运营不能撤厂家发起的
        as(operator(FIRST_REVIEWER), () -> assertError(() -> fx.service.withdrawByOperator(byMill),
                ScopeChangeErrorCode.SCOPE_CHANGE_NOT_INITIATOR));
        // 厂家不能撤运营发起的；别的运营也不能
        as(upstreamAdmin(other), () -> assertError(() -> fx.service.withdrawByMill(byOperator),
                ScopeChangeErrorCode.SCOPE_CHANGE_NOT_INITIATOR));
        as(operator(SECOND_REVIEWER), () -> assertError(() -> fx.service.withdrawByOperator(byOperator),
                ScopeChangeErrorCode.SCOPE_CHANGE_NOT_INITIATOR));
        as(operator(FIRST_REVIEWER), () -> assertError(() -> fx.service.withdrawByOperator(9_999L),
                ScopeChangeErrorCode.SCOPE_CHANGE_NOT_FOUND));
        assertThat(fx.change(byMill).status()).isEqualTo(ScopeChangeStatus.PENDING_REVIEW);
        assertThat(fx.change(byOperator).status()).isEqualTo(ScopeChangeStatus.PENDING_REVIEW);

        clear();
        ChangeView withdrawn = call(operator(FIRST_REVIEWER), () -> fx.service.withdrawByOperator(byOperator));
        assertThat(withdrawn.change().status()).isEqualTo(ScopeChangeStatus.WITHDRAWN);
        assertThat(audited().get(0).event().targetEnterpriseId())
                .isEqualTo(other);
    }

    @Test
    void 待资格审核的不能撤回_不能复核_不会被执行() {
        long ent = fx.approved(STEEL);
        long changeId = fx.add(ent, PIPE).change().changeId();
        as(upstreamAdmin(ent), () -> assertError(() -> fx.service.withdrawByMill(changeId),
                ScopeChangeErrorCode.SCOPE_CHANGE_TRANSITION_NOT_ALLOWED));
        as(operator(SECOND_REVIEWER), () -> {
            assertError(() -> fx.service.review(changeId, true, fx.today(), null),
                    ScopeChangeErrorCode.SCOPE_CHANGE_TRANSITION_NOT_ALLOWED);
            assertError(() -> fx.service.review(changeId, false, null, "不同意"),
                    ScopeChangeErrorCode.SCOPE_CHANGE_TRANSITION_NOT_ALLOWED);
        });
        assertThat(fx.executor.executeIfDue(changeId)).isFalse();
        assertThat(fx.executor.executeDue()).isZero();
        assertThat(fx.change(changeId).status()).isEqualTo(ScopeChangeStatus.PENDING_QUALIFICATION);
        assertThat(fx.change(changeId).statusVersion()).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 权限

    @Test
    void 权限_安全审计员只能看_运营不能替厂家提交_厂家不能进运营的入口_只读成员不能提交() {
        long ent = fx.approved(STEEL, PIPE);
        long changeId = fx.reduce(ent, PIPE).change().changeId();
        as(platform(601, Role.OP_AUDITOR), () -> {
            assertThat(fx.service.page(null, null, null, null, 20).items()).isNotEmpty();
            assertThat(fx.service.detail(changeId).view().reviewable()).as("只读的人看到的是不能复核").isFalse();
            assertError(() -> fx.service.review(changeId, true, fx.today(), null), CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.service.initiateReduce(ent, List.of(STEEL), "原因", fx.today(), true),
                    CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.service.previewReduceFor(ent, List.of(STEEL)), CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.service.withdrawByOperator(changeId), CommonErrorCode.FORBIDDEN);
        });
        as(platform(602, Role.OP_FINANCE), () -> assertError(() -> fx.service.page(null, null, null, null, 20),
                CommonErrorCode.FORBIDDEN));
        as(operator(FIRST_REVIEWER), () -> {
            assertError(fx.service::mine, CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.service.submitReduce(List.of(PIPE), null, true), CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.service.withdrawByMill(changeId), CommonErrorCode.FORBIDDEN);
        });
        as(upstreamAdmin(ent), () -> {
            assertError(() -> fx.service.page(null, null, null, null, 20), CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.service.review(changeId, true, fx.today(), null), CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.service.records(null, 20), CommonErrorCode.FORBIDDEN);
        });
        var readonly = new com.sdp.common.context.CurrentUser(ent * 10 + 5, ent,
                com.sdp.common.context.PortalSide.UPSTREAM, java.util.Set.of(Role.UP_READONLY.code()), "up-ro",
                "只读成员");
        as(readonly, () -> {
            assertError(() -> fx.service.submitReduce(List.of(PIPE), null, true), CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.service.withdrawByMill(changeId), CommonErrorCode.FORBIDDEN);
        });
        assertThat(fx.change(changeId).status()).isEqualTo(ScopeChangeStatus.PENDING_REVIEW);
    }

    // ---------------------------------------------------------------- 列表

    @Test
    void 列表_厂家只看到本企业的_运营按类型状态名称筛_键集翻页不重不漏_操作记录新的在前() {
        long ent = fx.approved(STEEL, PIPE, NS);
        long other = fx.approved(STEEL, PIPE);
        long reduce = fx.reduce(ent, PIPE).change().changeId();
        long add = fx.add(ent, PLATE).change().changeId();
        long theirs = fx.reduce(other, PIPE).change().changeId();

        List<ChangeView> mine = call(upstreamAdmin(ent), fx.service::mine);
        assertThat(mine).extracting(view -> view.change().changeId()).containsExactly(add, reduce);
        assertThat(mine.get(0).withdrawable()).as("待资格审核").isFalse();
        assertThat(mine.get(1).withdrawable()).as("本企业发起、待复核").isTrue();

        String name = fx.qualification(ent).enterpriseName();
        assertThat(pageIds(ScopeChangeType.REDUCE, ScopeChangeStatus.PENDING_REVIEW, name)).containsExactly(reduce);
        assertThat(pageIds(ScopeChangeType.ADD, null, name)).containsExactly(add);
        assertThat(pageIds(null, ScopeChangeStatus.PENDING_QUALIFICATION, name)).containsExactly(add);
        assertThat(pageIds(null, null, name)).containsExactly(add, reduce);
        assertThat(pageIds(null, null, "没有这个名字_%")).isEmpty();
        assertThat(pageIds(null, ScopeChangeStatus.PENDING_REVIEW, null)).contains(reduce, theirs).doesNotContain(add);

        // 一页一张往下翻：新的在前，不重不漏
        List<Long> walked = new ArrayList<>();
        String cursor = null;
        do {
            String at = cursor;
            var page = call(operator(FIRST_REVIEWER), () -> fx.service.page(null, null, null, at, 1));
            page.items().forEach(view -> walked.add(view.change().changeId()));
            cursor = page.nextCursor();
        } while (cursor != null && walked.size() < 500);
        assertThat(walked).doesNotHaveDuplicates().isSortedAccordingTo((a, b) -> Long.compare(b, a))
                .contains(reduce, add, theirs);
        assertThat(walked.subList(0, 3)).containsExactly(theirs, add, reduce);

        var records = call(operator(FIRST_REVIEWER), () -> fx.service.records(null, 2));
        assertThat(records.items()).hasSize(2);
        assertThat(records.items().get(0).changeId()).isEqualTo(theirs);
        assertThat(records.items().get(1).changeId()).isEqualTo(add);
        assertThat(records.nextCursor()).isNotNull();
        var next = call(operator(FIRST_REVIEWER), () -> fx.service.records(records.nextCursor(), 2));
        assertThat(next.items().get(0).changeId()).isEqualTo(reduce);
        assertThatThrownBy(() -> as(operator(FIRST_REVIEWER), () -> fx.service.page(null, null, null, null, 101)))
                .isInstanceOf(IllegalArgumentException.class);
        as(operator(FIRST_REVIEWER), () -> assertError(() -> fx.service.detail(9_999L),
                ScopeChangeErrorCode.SCOPE_CHANGE_NOT_FOUND));
    }

    // ---------------------------------------------------------------- 并发和带条件的更新

    @Test
    void 并发_八个人同时减同一个大类_只有一张提交成功_其余报3916() throws Exception {
        long ent = fx.approved(STEEL, PIPE);
        List<Object> results = race(8, i -> () -> fx.reduce(ent, PIPE).change().changeId());
        assertThat(results.stream().filter(Long.class::isInstance)).hasSize(1);
        assertThat(results.stream().filter(result -> !(result instanceof Long)))
                .allSatisfy(error -> assertThat(error).isInstanceOfSatisfying(
                        com.sdp.common.error.BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(ScopeChangeErrorCode.SCOPE_CHANGE_ALREADY_OPEN)));
        assertThat(fx.changeStore.listOfEnterprise(ent, 20)).as("没提交成的整个回滚，不留变更单").hasSize(1);
        assertThat(fx.changeStore.openCategories(List.of(ent))).hasSize(1);
    }

    @Test
    void 同一家企业同一个大类同时只有一张没有办完的_是唯一键保证的_办完就放开() {
        long ent = fx.approved(STEEL, PIPE);
        long changeId = fx.reduce(ent, PIPE).change().changeId();
        // 绕过规则直接写：库里的唯一键拦住
        assertThatThrownBy(() -> fx.changeStore.insertCategories(List.of(new ScopeChangeCategory(changeId + 1, PIPE,
                ent, true, List.of(), ScopeImpact.UNKNOWN)), fx.now())).isInstanceOf(DuplicateKeyException.class);
        fx.changeStore.closeCategories(changeId, fx.now());
        fx.changeStore.insertCategories(List.of(new ScopeChangeCategory(changeId + 1, PIPE, ent, true, List.of(),
                ScopeImpact.UNKNOWN)), fx.now());
        assertThat(fx.changeStore.openCategories(List.of(ent))).extracting(OpenCategory::changeId)
                .containsExactly(changeId + 1);
    }

    @Test
    void 并发_两个运营同时复核同一张_只有一个改得动() throws Exception {
        long ent = fx.approved(STEEL, PIPE);
        long changeId = fx.reduce(ent, PIPE).change().changeId();
        LocalDate later = fx.today().plusDays(5);
        List<Object> results = race(6, i -> () -> call(operator(700 + i),
                () -> fx.service.review(changeId, i % 2 == 0, later, "并发复核")).change().status());
        assertThat(results.stream().filter(ScopeChangeStatus.class::isInstance)).hasSize(1);
        assertThat(results.stream().filter(result -> !(result instanceof ScopeChangeStatus)))
                .allSatisfy(error -> assertThat(error).isInstanceOfSatisfying(
                        com.sdp.common.error.BizException.class, e -> assertThat(e.errorCode()).isIn(
                                ScopeChangeErrorCode.SCOPE_CHANGE_STATUS_CONFLICT,
                                ScopeChangeErrorCode.SCOPE_CHANGE_TRANSITION_NOT_ALLOWED)));
        ScopeChange after = fx.change(changeId);
        assertThat(after.statusVersion()).isEqualTo(2);
        assertThat(fx.changeStore.recordsOf(changeId, 10)).hasSize(2);
    }

    @Test
    void 并发_几个实例同时执行到生效日的变更单_只执行一次() throws Exception {
        long ent = fx.approved(STEEL, PIPE, NS);
        long changeId = fx.reduce(ent, PIPE).change().changeId();
        fx.approve(changeId, fx.today().plusDays(1));
        fx.clock.advance(Duration.ofDays(1));
        clear();
        List<Object> results = race(6, i -> fx.executor::executeDue);
        assertThat(results).allSatisfy(result -> assertThat(result).isInstanceOf(Integer.class));
        assertThat(results.stream().mapToInt(result -> (Integer) result).sum()).isEqualTo(1);
        assertThat(fx.events).hasSize(1);
        assertThat(fx.notifications.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS)).hasSize(1);
        assertThat(fx.changeStore.recordsOf(changeId, 10)).filteredOn(r -> r.action() == ScopeChangeAction.EXECUTE)
                .hasSize(1);
        assertThat(fx.change(changeId).statusVersion()).isEqualTo(3);
        assertThat(fx.scopeCodes(ent)).containsExactly(NS, STEEL);
    }

    @Test
    void 带条件的更新_状态或版本对不上就改不动() {
        long ent = fx.approved(STEEL, PIPE);
        ScopeChange stale = fx.reduce(ent, PIPE).change();
        as(upstreamAdmin(ent), () -> fx.service.withdrawByMill(stale.changeId()));
        // 手里拿的还是待复核的那一版
        assertThat(fx.changeStore.update(stale, stale.reviewed(ScopeChangeStatus.PENDING_EFFECTIVE, fx.today(), 502,
                "某人", fx.now(), null), fx.now())).isFalse();
        ScopeChange current = fx.change(stale.changeId());
        assertThat(current.status()).isEqualTo(ScopeChangeStatus.WITHDRAWN);
        // 状态对、版本不对也改不动
        ScopeChange wrongVersion = new ScopeChange(current.changeId(), current.changeNo(), current.buyerId(),
                current.buyerName(), current.enterpriseId(), current.enterpriseName(), current.qualificationId(),
                current.type(), current.origin(), current.status(), current.statusVersion() - 1, current.reason(),
                current.effectiveDate(), current.impactAvailable(), current.applicationId(),
                current.applicationNo(), current.submittedBy(), current.submittedByName(), current.submittedAt(),
                current.reviewerId(), current.reviewerName(), current.reviewedAt(), current.reviewNote(),
                current.executedAt());
        assertThat(fx.changeStore.update(wrongVersion, wrongVersion.with(ScopeChangeStatus.REJECTED), fx.now()))
                .isFalse();
        assertThat(fx.change(stale.changeId())).isEqualTo(current);
    }

    @Test
    void 留痕写不进去_业务也不落库() {
        long ent = fx.approved(STEEL, PIPE);
        clear();
        fx.audit.failWrites(true);
        try {
            assertThatThrownBy(() -> fx.reduce(ent, PIPE)).isInstanceOf(RuntimeException.class);
        } finally {
            fx.audit.failWrites(false);
        }
        assertThat(fx.changeStore.listOfEnterprise(ent, 10)).isEmpty();
        assertThat(fx.changeStore.openCategories(List.of(ent))).isEmpty();
        assertThat(fx.notifications.of(NotifyEvent.OP_PENDING_REVIEW)).isEmpty();
    }

    @Test
    void 订阅事件的一方出错_执行照样算成() {
        long ent = fx.approved(STEEL, PIPE);
        long changeId = fx.reduce(ent, PIPE).change().changeId();
        fx.executor.setPublisher(event -> {
            throw new IllegalStateException("订阅方出错");
        });
        try {
            assertThat(fx.approve(changeId, fx.today()).change().status()).isEqualTo(ScopeChangeStatus.EXECUTED);
        } finally {
            fx.executor.setPublisher(fx.events::add);
        }
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL);
    }

    // ---------------------------------------------------------------- 调度

    @Test
    void 调度_间隔是零不跑_配了间隔就隔一会儿把到了生效日的执行掉_一轮出错下一轮照跑() throws Exception {
        long ent = fx.approved(STEEL, PIPE);
        long changeId = fx.reduce(ent, PIPE).change().changeId();
        fx.approve(changeId, fx.today().plusDays(1));
        fx.clock.advance(Duration.ofDays(1));

        ScopeChangeExecuteScheduler off = new ScopeChangeExecuteScheduler(fx.executor, Duration.ZERO);
        off.start();
        assertThat(off.isRunning()).as("间隔是 0 的应用不跑").isFalse();

        ScopeChangeExecuteScheduler scheduler = new ScopeChangeExecuteScheduler(fx.executor, Duration.ofMillis(50));
        fx.audit.failWrites(true);
        try {
            scheduler.start();
            assertThat(scheduler.isRunning()).isTrue();
            Thread.sleep(400);
            assertThat(fx.change(changeId).status()).as("留痕写不进去的那几轮执行不了")
                    .isEqualTo(ScopeChangeStatus.PENDING_EFFECTIVE);
            fx.audit.failWrites(false);
            long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
            while (fx.change(changeId).status() != ScopeChangeStatus.EXECUTED && System.nanoTime() < deadline) {
                Thread.sleep(50);
            }
            assertThat(fx.change(changeId).status()).as("前面几轮出过错，后面的照跑").isEqualTo(ScopeChangeStatus.EXECUTED);
        } finally {
            fx.audit.failWrites(false);
            scheduler.stop();
        }
        assertThat(scheduler.isRunning()).isFalse();
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL);
        assertThat(fx.changeStore.recordsOf(changeId, 10)).filteredOn(r -> r.action() == ScopeChangeAction.EXECUTE)
                .hasSize(1);
    }

    // ---------------------------------------------------------------- 集团

    @Test
    void 集团_成员企业减少大类_购买主体的范围是并集_别的成员还有就还看得到() {
        long head = fx.approved(STEEL, PIPE);
        long member = fx.approved(PIPE, NS);
        long buyerId = fx.buyerIdOf(head);
        fx.join(buyerId, member);
        assertThat(fx.buyerIdOf(member)).isEqualTo(buyerId);
        assertThat(fx.scopeCodes(head)).containsExactly(NS, STEEL, PIPE);

        // 成员减掉配套辅材：只有它有，范围里就没有了
        ChangeView ns = fx.reduce(member, NS);
        assertThat(ns.change().buyerId()).as("变更单记在归并到的购买主体上").isEqualTo(buyerId);
        clear();
        fx.approve(ns.change().changeId(), fx.today());
        assertThat(fx.scopeCodes(head)).containsExactly(STEEL, PIPE);
        assertThat(fx.events.get(0).buyerId()).isEqualTo(buyerId);
        assertThat(fx.events.get(0).enterpriseId()).isEqualTo(member);
        assertThat(fx.events.get(0).scopeAfter()).containsExactly(STEEL, PIPE);

        // 本部减掉管材：成员还有，范围里还在
        ChangeView pipe = fx.reduce(head, PIPE);
        clear();
        fx.approve(pipe.change().changeId(), fx.today());
        assertThat(fx.scopeCodes(head)).containsExactly(STEEL, PIPE);
        assertThat(fx.scope.ownCategoriesOf(head)).extracting(c -> c.categoryCode()).containsExactly(STEEL);
        assertThat(fx.events.get(0).categoryCodes()).containsExactly(PIPE);
        assertThat(fx.events.get(0).scopeAfter()).as("事件里是并集，管材还在").containsExactly(STEEL, PIPE);
    }

    // ---------------------------------------------------------------- 和到期复核一起办

    @Test
    void 到期复核在审时减少的大类执行了_到期复核通过以后不会把它登记回来() {
        long ent = fx.approved(STEEL, PIPE);
        LocalDate validTo = fx.qualification(ent).validTo();
        fx.clock.advance(Duration.ofDays(ChronoUnit.DAYS.between(fx.today(), validTo) - 20));
        // 到期复核照现在登记的两个大类报
        long renewal = fx.submit(ent, STEEL, PIPE).application().application().applicationId();
        assertThat(fx.application(renewal).type()).isEqualTo(ApplicationType.RENEWAL);
        // 审的过程中减少管材并且执行了
        long changeId = fx.reduce(ent, PIPE).change().changeId();
        fx.approve(changeId, fx.today());
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL);

        fx.firstReview(renewal, fx.passCommand(renewal, validTo.plusYears(1)));
        fx.secondPass(renewal);
        assertThat(fx.qualification(ent).validTo()).isEqualTo(validTo.plusYears(1));
        assertThat(activeCodes(ent)).as("已经移出的管材不回来").containsExactly(STEEL);
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL);
    }

    @Test
    void 到期复核提交以后才加上的大类_到期复核通过时保留_有效期一起延() {
        long ent = fx.approved(STEEL);
        LocalDate validTo = fx.qualification(ent).validTo();
        fx.clock.advance(Duration.ofDays(ChronoUnit.DAYS.between(fx.today(), validTo) - 20));
        long renewal = fx.submit(ent, STEEL).application().application().applicationId();
        // 到期复核在审的时候，增加管材的变更单走完并且执行了
        fx.clock.advance(Duration.ofHours(1));
        ChangeView added = fx.add(ent, PIPE);
        fx.passQualification(added);
        fx.approve(added.change().changeId(), fx.today());
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL, PIPE);
        assertThat(registered(ent, PIPE).validTo()).isEqualTo(validTo);

        fx.clock.advance(Duration.ofHours(1));
        LocalDate newValidTo = validTo.plusYears(1);
        fx.firstReview(renewal, fx.passCommand(renewal, newValidTo));
        fx.secondPass(renewal);
        assertThat(activeCodes(ent)).containsExactly(STEEL, PIPE);
        RegisteredCategory pipe = registered(ent, PIPE);
        assertThat(pipe.validTo()).as("跟着新的有效期").isEqualTo(newValidTo);
        assertThat(pipe.sourceApplicationId()).as("还是那份资格变更的申请").isEqualTo(added.change().applicationId());
        assertThat(fx.qualification(ent).hasSteel()).isTrue();
        fx.clock.advance(Duration.ofDays(30));
        assertThat(fx.scopeCodes(ent)).as("过了原来的有效期，两个大类都还有效").containsExactly(STEEL, PIPE);
    }

    @Test
    void 到期复核提交以前就加上的大类_厂家这次没有报_到期复核通过以后不再登记() {
        long ent = fx.approved(STEEL);
        ChangeView added = fx.add(ent, PIPE);
        fx.passQualification(added);
        fx.approve(added.change().changeId(), fx.today());
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL, PIPE);

        LocalDate validTo = fx.qualification(ent).validTo();
        fx.clock.advance(Duration.ofDays(ChronoUnit.DAYS.between(fx.today(), validTo) - 20));
        // 到期复核只报建筑钢材：管材是厂家自己不要了
        long renewal = fx.submit(ent, STEEL).application().application().applicationId();
        fx.firstReview(renewal, fx.passCommand(renewal, validTo.plusYears(1)));
        fx.secondPass(renewal);
        assertThat(activeCodes(ent)).containsExactly(STEEL);
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL);
    }

    @Test
    void 资格暂停期间到了生效日_照常执行_登记和变更单一致_恢复以后看到的是变更后的范围() {
        long ent = fx.approved(STEEL, PIPE);
        long changeId = fx.reduce(ent, PIPE).change().changeId();
        fx.approve(changeId, fx.today().plusDays(2));
        suspend(ent);
        assertThat(fx.scope.categoryCodesOfEnterprise(ent)).as("暂停期间什么都看不到").isEmpty();
        fx.clock.advance(Duration.ofDays(2));
        clear();
        assertThat(fx.executor.executeDue()).isEqualTo(1);
        assertThat(fx.change(changeId).status()).isEqualTo(ScopeChangeStatus.EXECUTED);
        assertThat(activeCodes(ent)).containsExactly(STEEL);
        assertThat(fx.qualification(ent).status()).isEqualTo(QualificationStatus.SUSPENDED);
        assertThat(fx.events.get(0).scopeAfter()).as("资格不是有效的，事件里的范围是空的").isEmpty();
        long id = fx.qualification(ent).qualificationId();
        as(operator(FIRST_REVIEWER), () -> fx.reviews.resume(id, "整改完成"));
        assertThat(fx.scopeCodes(ent)).containsExactly(STEEL);
    }

    // ---------------------------------------------------------------- 小工具

    private void suspend(long enterpriseId) {
        long id = fx.qualification(enterpriseId).qualificationId();
        as(operator(FIRST_REVIEWER), () -> fx.reviews.suspend(id, SuspendReason.values()[0], "核查中"));
        assertThat(fx.qualification(enterpriseId).status()).isEqualTo(QualificationStatus.SUSPENDED);
    }

    private List<String> activeCodes(long enterpriseId) {
        return fx.qualifications.categoriesOf(fx.qualification(enterpriseId).qualificationId()).stream()
                .filter(RegisteredCategory::active).map(RegisteredCategory::categoryCode).sorted().toList();
    }

    private RegisteredCategory registered(long enterpriseId, String code) {
        return fx.qualifications.categoriesOf(fx.qualification(enterpriseId).qualificationId()).stream()
                .filter(category -> category.categoryCode().equals(code)).findFirst().orElseThrow();
    }

    private List<String> items(NotifyEvent event) {
        return fx.notifications.of(event).stream().map(request -> request.variables().get("item")).toList();
    }

    private List<Long> pageIds(ScopeChangeType type, ScopeChangeStatus status, String keyword) {
        return call(operator(FIRST_REVIEWER), () -> fx.service.page(type, status, keyword, null, 50)).items().stream()
                .map(view -> view.change().changeId()).toList();
    }

    /** 几个线程同时做同一件事。返回各自的结果；出错的那一个的结果是它抛出的异常。 */
    private static <T> List<Object> race(int threads, java.util.function.IntFunction<Callable<T>> work)
            throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<T> task = work.apply(i);
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        return task.call();
                    } catch (Exception e) {
                        return e;
                    }
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
