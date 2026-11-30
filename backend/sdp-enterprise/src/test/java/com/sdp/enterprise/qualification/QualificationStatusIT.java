package com.sdp.enterprise.qualification;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static com.sdp.enterprise.qualification.QualificationFixture.FIRST_REVIEWER;
import static com.sdp.enterprise.qualification.QualificationFixture.NS;
import static com.sdp.enterprise.qualification.QualificationFixture.PIPE;
import static com.sdp.enterprise.qualification.QualificationFixture.SECOND_REVIEWER;
import static com.sdp.enterprise.qualification.QualificationFixture.STEEL;
import static com.sdp.enterprise.qualification.QualificationFixture.call;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.enterprise.qualification.QualificationOpsViews.ApplicationDetail;
import com.sdp.enterprise.qualification.QualificationView.SubmitKind;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 拿到资格以后的变化（SM-01 的暂停、恢复、撤销、到期、到期复核、撤销以后重新申请），连真的 TiDB（it_qual_st_ 临时表）。
 */
class QualificationStatusIT {

    private static QualificationItDb db;
    private QualificationFixture fx;

    @BeforeAll
    static void createTables() {
        db = QualificationItDb.create("it_qual_st_");
    }

    @AfterAll
    static void dropTables() {
        if (db != null) {
            db.close();
        }
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        db.seedItems();
        fx = new QualificationFixture(db);
    }

    // ---------------------------------------------------------------- 暂停、恢复

    @Test
    void 暂停_已通过到已暂停_原因和依据必填_通知企业_恢复以后回到已通过_有效期不变() {
        long ent = fx.approved(STEEL);
        long id = fx.qualification(ent).qualificationId();
        LocalDate validTo = fx.qualification(ent).validTo();
        fx.notifications.clear();

        as(operator(FIRST_REVIEWER), () -> {
            assertError(() -> fx.reviews.suspend(id, null, "x"), CommonErrorCode.REQUIRED_FIELD_MISSING);
            assertError(() -> fx.reviews.suspend(id, SuspendReason.MATERIAL_EXPIRED, " "),
                    QualificationErrorCode.QUALIFICATION_BASIS_REQUIRED);
            assertError(() -> fx.reviews.resume(id, null),
                    QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
        });
        QualificationView suspended = call(operator(FIRST_REVIEWER),
                () -> fx.reviews.suspend(id, SuspendReason.MATERIAL_EXPIRED, "排污许可证已过期"));
        assertThat(suspended.status()).isEqualTo(QualificationStatus.SUSPENDED);
        assertThat(suspended.qualification().reasonCode()).isEqualTo(SuspendReason.MATERIAL_EXPIRED);
        assertThat(suspended.qualification().statusNote()).isEqualTo("排污许可证已过期");
        assertThat(suspended.records().get(0).step()).isEqualTo(RecordStep.SUSPEND);
        assertThat(suspended.records().get(0).fromStatus()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(fx.notifications.of(NotifyEvent.UP_QUALIFICATION_STATUS_CHANGED)).hasSize(1);
        assertThat(fx.notifications.of(NotifyEvent.UP_QUALIFICATION_STATUS_CHANGED).get(0).variables())
                .containsEntry("status", "已暂停");
        assertThat(fx.audit.of(AuditAction.QUALIFICATION_STATUS_CHANGE)).isNotEmpty();
        assertThat(fx.captured.last().after()).containsEntry("资格状态", "SUSPENDED");

        // 暂停期间：没有有效资格，登记的大类不算数；不能再暂停
        assertThat(fx.scope.qualified(ent)).isFalse();
        assertThat(fx.scope.statusOf(ent)).isEqualTo(QualificationStatus.SUSPENDED);
        assertThat(fx.scope.categoriesOfEnterprise(ent)).isEmpty();
        as(operator(FIRST_REVIEWER), () -> assertError(
                () -> fx.reviews.suspend(id, SuspendReason.OTHER, "x"),
                QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED));

        fx.notifications.clear();
        QualificationView resumed = call(operator(SECOND_REVIEWER), () -> fx.reviews.resume(id, null));
        assertThat(resumed.status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(resumed.qualification().validTo()).isEqualTo(validTo);
        assertThat(resumed.qualification().reasonCode()).isNull();
        assertThat(resumed.records().get(0).step()).isEqualTo(RecordStep.RESUME);
        // 恢复不在通知事件清单里，不发
        assertThat(fx.notifications.published()).isEmpty();
        assertThat(fx.scope.qualified(ent)).isTrue();
        assertThat(fx.scope.categoriesOfEnterprise(ent)).hasSize(1);
    }

    // ---------------------------------------------------------------- 撤销（一人提出、另一人确认）

    @Test
    void 撤销_一人提出时状态不变_提出的人自己不能确认_另一人确认才变成已撤销_品牌让出来() {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, fx.branded(ent, "让出来的品牌", STEEL)).application().application()
                .applicationId();
        fx.firstPass(applicationId);
        fx.secondPass(applicationId);
        long id = fx.qualification(ent).qualificationId();
        fx.notifications.clear();

        as(operator(FIRST_REVIEWER), () -> {
            assertError(() -> fx.reviews.proposeRevoke(id, null, "x"), CommonErrorCode.REQUIRED_FIELD_MISSING);
            assertError(() -> fx.reviews.proposeRevoke(id, SuspendReason.FALSE_DECLARATION, null),
                    QualificationErrorCode.QUALIFICATION_BASIS_REQUIRED);
            assertError(() -> fx.reviews.decideRevoke(id, true, null),
                    QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
        });
        QualificationView proposed = call(operator(FIRST_REVIEWER),
                () -> fx.reviews.proposeRevoke(id, SuspendReason.FALSE_DECLARATION, "质量证明书是别家的"));
        assertThat(proposed.status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(proposed.qualification().revokeProposal().proposedBy()).isEqualTo(FIRST_REVIEWER);
        assertThat(proposed.qualification().revokeProposal().reason()).isEqualTo(SuspendReason.FALSE_DECLARATION);
        assertThat(proposed.records().get(0).step()).isEqualTo(RecordStep.REVOKE_PROPOSE);
        assertThat(proposed.records().get(0).toStatus()).isEqualTo(QualificationStatus.APPROVED);
        // 只是提出：资格仍然有效，企业不收通知
        assertThat(fx.scope.qualified(ent)).isTrue();
        assertThat(fx.notifications.published()).isEmpty();

        as(operator(FIRST_REVIEWER), () -> {
            assertError(() -> fx.reviews.decideRevoke(id, true, null),
                    QualificationErrorCode.QUALIFICATION_SECOND_REVIEWER_SAME);
            assertError(() -> fx.reviews.decideRevoke(id, false, "我自己反悔"),
                    QualificationErrorCode.QUALIFICATION_SECOND_REVIEWER_SAME);
        });
        // 已经有人提出了，别人不能再提一次
        as(operator(SECOND_REVIEWER), () -> assertError(
                () -> fx.reviews.proposeRevoke(id, SuspendReason.OTHER, "再提一次"),
                QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED));

        QualificationView revoked = call(operator(SECOND_REVIEWER), () -> fx.reviews.decideRevoke(id, true, "属实"));
        assertThat(revoked.status()).isEqualTo(QualificationStatus.REVOKED);
        assertThat(revoked.qualification().revokeProposal()).isNull();
        assertThat(revoked.qualification().reasonCode()).isEqualTo(SuspendReason.FALSE_DECLARATION);
        assertThat(revoked.qualification().statusNote()).isEqualTo("质量证明书是别家的");
        assertThat(revoked.records().get(0).step()).isEqualTo(RecordStep.REVOKE);
        assertThat(revoked.records().get(0).operatorId()).isEqualTo(SECOND_REVIEWER);
        assertThat(revoked.records().get(0).basis()).isEqualTo("质量证明书是别家的；确认：属实");
        assertThat(revoked.brands()).isEmpty();
        assertThat(fx.scope.qualified(ent)).isFalse();
        assertThat(fx.scope.categoriesOfEnterprise(ent)).isEmpty();
        assertThat(fx.notifications.of(NotifyEvent.UP_QUALIFICATION_STATUS_CHANGED)).hasSize(1);
        assertThat(fx.notifications.of(NotifyEvent.UP_QUALIFICATION_STATUS_CHANGED).get(0).variables())
                .containsEntry("status", "已撤销");

        // 品牌让出来了：别的厂家可以登记同名品牌
        long other = fx.newCertified();
        long otherApplication = fx.submit(other, fx.branded(other, "让出来的品牌", STEEL)).application()
                .application().applicationId();
        assertThat(fx.detail(otherApplication).brandClashes()).isEmpty();
    }

    @Test
    void 撤销_另一人不同意_提议作废_资格不变_要写依据_之后可以重新提出() {
        long ent = fx.approved(STEEL);
        long id = fx.qualification(ent).qualificationId();
        as(operator(FIRST_REVIEWER), () -> fx.reviews.proposeRevoke(id, SuspendReason.PRODUCTION_STOPPED, "听说停产"));
        as(operator(SECOND_REVIEWER), () -> assertError(() -> fx.reviews.decideRevoke(id, false, null),
                QualificationErrorCode.QUALIFICATION_BASIS_REQUIRED));
        QualificationView declined = call(operator(SECOND_REVIEWER),
                () -> fx.reviews.decideRevoke(id, false, "核实仍在生产"));
        assertThat(declined.status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(declined.qualification().revokeProposal()).isNull();
        assertThat(declined.records().get(0).step()).isEqualTo(RecordStep.REVOKE_DECLINE);
        assertThat(declined.records().get(0).basis()).isEqualTo("核实仍在生产");
        assertThat(fx.scope.qualified(ent)).isTrue();
        QualificationView again = call(operator(SECOND_REVIEWER),
                () -> fx.reviews.proposeRevoke(id, SuspendReason.OTHER, "再核"));
        assertThat(again.qualification().revokeProposal().proposedBy()).isEqualTo(SECOND_REVIEWER);
    }

    @Test
    void 撤销_已暂停的也能撤销_已到期和还在审的不能_撤销以后企业可以重新申请() {
        long ent = fx.approved(STEEL);
        long id = fx.qualification(ent).qualificationId();
        as(operator(FIRST_REVIEWER), () -> fx.reviews.suspend(id, SuspendReason.PRODUCTION_STOPPED, "停产"));
        as(operator(FIRST_REVIEWER), () -> fx.reviews.proposeRevoke(id, SuspendReason.PRODUCTION_STOPPED, "长期停产"));
        QualificationView revoked = call(operator(SECOND_REVIEWER), () -> fx.reviews.decideRevoke(id, true, null));
        assertThat(revoked.status()).isEqualTo(QualificationStatus.REVOKED);
        assertThat(revoked.records().get(0).fromStatus()).isEqualTo(QualificationStatus.SUSPENDED);
        assertThat(revoked.records().get(0).basis()).isEqualTo("长期停产");
        // 已撤销的不能恢复、不能再撤销
        as(operator(FIRST_REVIEWER), () -> {
            assertError(() -> fx.reviews.resume(id, null),
                    QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
            assertError(() -> fx.reviews.proposeRevoke(id, SuspendReason.OTHER, "x"),
                    QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
            assertError(() -> fx.reviews.startRenewal(id),
                    QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
        });

        // 重新申请：已撤销到待初审，是一份新的首次申请，走完又是已通过
        assertThat(fx.mine(ent).submitKind()).isEqualTo(SubmitKind.REAPPLY);
        QualificationView again = fx.submit(ent, STEEL, NS);
        assertThat(again.status()).isEqualTo(QualificationStatus.PENDING_FIRST);
        assertThat(again.application().application().type()).isEqualTo(ApplicationType.FIRST);
        assertThat(again.qualification().reasonCode()).isNull();
        long applicationId = again.application().application().applicationId();
        fx.firstPass(applicationId);
        ApplicationDetail passed = fx.secondPass(applicationId);
        assertThat(passed.qualification().status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(passed.registered()).filteredOn(RegisteredCategory::active)
                .extracting(RegisteredCategory::categoryCode).containsExactlyInAnyOrder(STEEL, NS);

        // 还在审的不能撤销
        long pending = fx.newCertified();
        fx.submit(pending, STEEL);
        long pendingId = fx.qualification(pending).qualificationId();
        as(operator(FIRST_REVIEWER), () -> {
            assertError(() -> fx.reviews.proposeRevoke(pendingId, SuspendReason.OTHER, "x"),
                    QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
            assertError(() -> fx.reviews.suspend(pendingId, SuspendReason.OTHER, "x"),
                    QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
            assertError(() -> fx.reviews.suspend(123456789L, SuspendReason.OTHER, "x"),
                    QualificationErrorCode.QUALIFICATION_NOT_FOUND);
        });
    }

    // ---------------------------------------------------------------- 到期任务

    @Test
    void 到期任务_到了哪一档提醒哪一档_每档只提醒一次_过了有效期改成已到期_留痕是系统任务() {
        long ent = fx.approved(STEEL);
        long id = fx.qualification(ent).qualificationId();
        LocalDate validTo = fx.qualification(ent).validTo();
        fx.notifications.clear();

        assertThat(fx.expiry.runOnce()).isEqualTo(new QualificationExpiryJob.Result(0, 0));

        // 离到期 60 天
        fx.clock.advance(Duration.ofDays(remaining(validTo) - 60));
        assertThat(fx.expiry.runOnce()).isEqualTo(new QualificationExpiryJob.Result(0, 1));
        assertThat(fx.expiry.runOnce()).isEqualTo(new QualificationExpiryJob.Result(0, 0));
        assertThat(fx.qualification(ent).remindedDays()).isEqualTo(60);
        assertThat(fx.notifications.of(NotifyEvent.UP_QUALIFICATION_STATUS_CHANGED)).hasSize(1);
        assertThat(fx.notifications.of(NotifyEvent.UP_QUALIFICATION_STATUS_CHANGED).get(0).variables())
                .containsEntry("status", "即将到期");
        // 进了提醒期，厂家可以提交到期复核
        assertThat(fx.mine(ent).submitKind()).isEqualTo(SubmitKind.RENEWAL);

        // 离到期 45 天：不到下一档；30 天、7 天各一次
        fx.clock.advance(Duration.ofDays(15));
        assertThat(fx.expiry.runOnce().reminded()).isZero();
        fx.clock.advance(Duration.ofDays(15));
        assertThat(fx.expiry.runOnce().reminded()).isEqualTo(1);
        fx.clock.advance(Duration.ofDays(25));
        assertThat(fx.expiry.runOnce().reminded()).isEqualTo(1);
        assertThat(fx.expiry.runOnce().reminded()).isZero();
        assertThat(fx.qualification(ent).remindedDays()).isEqualTo(7);
        assertThat(fx.notifications.of(NotifyEvent.UP_QUALIFICATION_STATUS_CHANGED)).hasSize(3);

        // 有效期至当天还有效；过了这一天，任务跑之前只读入口已经按已到期算
        fx.clock.advance(Duration.ofDays(5));
        assertThat(fx.today()).isEqualTo(validTo);
        assertThat(fx.expiry.runOnce().expired()).isZero();
        assertThat(fx.scope.qualified(ent)).isTrue();
        fx.clock.advance(Duration.ofDays(1));
        assertThat(fx.qualification(ent).status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(fx.scope.qualified(ent)).isFalse();
        assertThat(fx.scope.statusOf(ent)).isEqualTo(QualificationStatus.EXPIRED);
        assertThat(fx.scope.categoriesOfEnterprise(ent)).isEmpty();

        fx.notifications.clear();
        fx.audit.clear();
        assertThat(fx.expiry.runOnce()).isEqualTo(new QualificationExpiryJob.Result(1, 0));
        assertThat(fx.expiry.runOnce()).isEqualTo(new QualificationExpiryJob.Result(0, 0));
        MillQualification expired = fx.qualification(ent);
        assertThat(expired.status()).isEqualTo(QualificationStatus.EXPIRED);
        assertThat(expired.validTo()).isEqualTo(validTo);
        QualificationView view = call(operator(FIRST_REVIEWER), () -> fx.reviews.qualification(id));
        assertThat(view.records().get(0).step()).isEqualTo(RecordStep.EXPIRE);
        assertThat(view.records().get(0).actor()).isEqualTo(QualificationActor.SCHEDULER);
        assertThat(view.records().get(0).operatorId()).isNull();
        assertThat(fx.audit.of(AuditAction.QUALIFICATION_STATUS_CHANGE)).isNotEmpty()
                .allMatch(row -> row.actor().userId() == null);
        // 已到期不在通知事件清单里，不发
        assertThat(fx.notifications.published()).isEmpty();
        // 已到期：不能暂停、不能撤销
        as(operator(FIRST_REVIEWER), () -> {
            assertError(() -> fx.reviews.suspend(id, SuspendReason.OTHER, "x"),
                    QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
            assertError(() -> fx.reviews.proposeRevoke(id, SuspendReason.OTHER, "x"),
                    QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
        });
    }

    @Test
    void 到期任务_已暂停的不会被改成已到期_从来没有提醒过又已经很近的只发最近一档() {
        long suspended = fx.approved(STEEL);
        long near = fx.approved(STEEL);
        long suspendedId = fx.qualification(suspended).qualificationId();
        as(operator(FIRST_REVIEWER), () -> fx.reviews.suspend(suspendedId, SuspendReason.OTHER, "核查中"));
        fx.notifications.clear();
        fx.clock.advance(Duration.ofDays(remaining(fx.qualification(near).validTo()) - 5));
        assertThat(fx.expiry.runOnce()).isEqualTo(new QualificationExpiryJob.Result(0, 1));
        assertThat(fx.qualification(near).remindedDays()).isEqualTo(7);
        assertThat(fx.qualification(suspended).remindedDays()).isNull();
        fx.clock.advance(Duration.ofDays(10));
        assertThat(fx.expiry.runOnce()).isEqualTo(new QualificationExpiryJob.Result(1, 0));
        assertThat(fx.qualification(suspended).status()).isEqualTo(QualificationStatus.SUSPENDED);
        assertThat(fx.qualification(near).status()).isEqualTo(QualificationStatus.EXPIRED);
    }

    // ---------------------------------------------------------------- 到期复核

    @Test
    void 到期复核_厂家在提醒期里提交_资格状态不变_两人审过以后延续有效期_提醒重新算() {
        long ent = fx.approved(STEEL, NS);
        LocalDate oldValidTo = fx.qualification(ent).validTo();
        LocalDate validFrom = fx.qualification(ent).validFrom();
        // 还没有进提醒期：不能提交
        QualificationSubmission early = fx.submission(ent, STEEL, NS);
        as(upstreamAdmin(ent), () -> assertError(() -> fx.applications.submit(early),
                QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED));

        fx.clock.advance(Duration.ofDays(remaining(oldValidTo) - 30));
        fx.expiry.runOnce();
        // 到期复核不能增加资格品类
        QualificationSubmission more = fx.submission(ent, STEEL, NS, PIPE);
        as(upstreamAdmin(ent), () -> assertError(() -> fx.applications.submit(more),
                QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID));

        QualificationView submitted = fx.submit(ent, STEEL, NS);
        assertThat(submitted.status()).isEqualTo(QualificationStatus.APPROVED);
        QualificationApplication renewal = submitted.application().application();
        assertThat(renewal.type()).isEqualTo(ApplicationType.RENEWAL);
        assertThat(renewal.status()).isEqualTo(ApplicationStatus.PENDING_FIRST);
        assertThat(submitted.submitKind()).isNull();
        // 复核期间资格照常有效
        assertThat(fx.scope.qualified(ent)).isTrue();
        // 已经有一份在审：不能再提交、运营不能再发起
        QualificationSubmission again = fx.submission(ent, STEEL);
        as(upstreamAdmin(ent), () -> assertError(() -> fx.applications.submit(again),
                QualificationErrorCode.QUALIFICATION_RENEWAL_IN_PROGRESS));
        long id = fx.qualification(ent).qualificationId();
        as(operator(FIRST_REVIEWER), () -> assertError(() -> fx.reviews.startRenewal(id),
                QualificationErrorCode.QUALIFICATION_RENEWAL_IN_PROGRESS));

        LocalDate newValidTo = oldValidTo.plusYears(1);
        fx.firstReview(renewal.applicationId(), FIRST_REVIEWER, fx.passCommand(renewal.applicationId(), newValidTo));
        assertThat(fx.qualification(ent).status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(fx.qualification(ent).validTo()).isEqualTo(oldValidTo);
        assertError(() -> fx.secondReview(renewal.applicationId(), FIRST_REVIEWER, ReviewResult.PASS, "x"),
                QualificationErrorCode.QUALIFICATION_SECOND_REVIEWER_SAME);
        ApplicationDetail passed = fx.secondPass(renewal.applicationId());
        MillQualification after = passed.qualification();
        assertThat(after.status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(after.validTo()).isEqualTo(newValidTo);
        assertThat(after.validFrom()).isEqualTo(validFrom);
        assertThat(after.remindedDays()).isNull();
        assertThat(passed.registered()).allMatch(c -> c.validTo().equals(newValidTo)
                && c.validFrom().equals(validFrom) && c.sourceApplicationId() == renewal.applicationId());
        assertThat(passed.records().get(0).fromStatus()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(passed.records().get(0).toStatus()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(passed.records().get(0).renewal()).isTrue();
    }

    @Test
    void 到期复核_只保留一部分大类_没有保留的不再登记_驳回时资格不变() {
        long ent = fx.approved(STEEL, NS);
        long id = fx.qualification(ent).qualificationId();
        LocalDate validTo = fx.qualification(ent).validTo();
        fx.clock.advance(Duration.ofDays(remaining(validTo) - 10));

        // 第一次到期复核被驳回：资格不变，仍然已通过，可以再提交
        long rejected = fx.submit(ent, STEEL, NS).application().application().applicationId();
        fx.firstReview(rejected, FIRST_REVIEWER,
                new FirstReviewCommand(ReviewResult.REJECT, "材料不清晰", null, null, null, null, null, null));
        assertThat(fx.qualification(ent).status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(fx.qualification(ent).statusNote()).isNull();
        assertThat(fx.application(rejected).status()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(fx.mine(ent).submitKind()).isEqualTo(SubmitKind.RENEWAL);

        // 第二次只报钢材
        long renewal = fx.submit(ent, STEEL).application().application().applicationId();
        fx.firstReview(renewal, FIRST_REVIEWER, fx.passCommand(renewal, validTo.plusYears(1)));
        ApplicationDetail passed = fx.secondPass(renewal);
        assertThat(passed.registered()).filteredOn(RegisteredCategory::active)
                .extracting(RegisteredCategory::categoryCode).containsExactly(STEEL);
        assertThat(passed.qualification().hasNonSteel()).isFalse();
        assertThat(fx.scope.categoryCodesOfEnterprise(ent)).containsExactly(STEEL);
        assertThat(call(operator(FIRST_REVIEWER), () -> fx.reviews.qualification(id)).categories()).hasSize(1);
    }

    @Test
    void 到期复核_到期复核里要求补充_资格不变_厂家补充后回到待初审() {
        long ent = fx.approved(STEEL);
        fx.clock.advance(Duration.ofDays(remaining(fx.qualification(ent).validTo()) - 10));
        long renewal = fx.submit(ent, STEEL).application().application().applicationId();
        fx.firstReview(renewal, FIRST_REVIEWER,
                new FirstReviewCommand(ReviewResult.SUPPLEMENT, "补一份新的质量证明书", null, null, null, null, null,
                        null));
        assertThat(fx.qualification(ent).status()).isEqualTo(QualificationStatus.APPROVED);
        QualificationView mine = fx.mine(ent);
        assertThat(mine.submitKind()).isEqualTo(SubmitKind.SUPPLEMENT);
        QualificationView resubmitted = fx.submit(ent, STEEL);
        assertThat(resubmitted.application().application().applicationId()).isEqualTo(renewal);
        assertThat(resubmitted.application().application().submitSeq()).isEqualTo(2);
        assertThat(resubmitted.application().application().status()).isEqualTo(ApplicationStatus.PENDING_FIRST);
        assertThat(resubmitted.status()).isEqualTo(QualificationStatus.APPROVED);
    }

    @Test
    void 到期复核_已到期以后由运营发起_内容照登记的抄过来_两人审过以后回到已通过() {
        long ent = fx.approved(STEEL, NS);
        long id = fx.qualification(ent).qualificationId();
        LocalDate oldValidTo = fx.qualification(ent).validTo();
        fx.clock.advance(Duration.ofDays(remaining(oldValidTo) + 3));
        fx.expiry.runOnce();
        assertThat(fx.qualification(ent).status()).isEqualTo(QualificationStatus.EXPIRED);
        fx.notifications.clear();

        ApplicationDetail started = call(operator(FIRST_REVIEWER), () -> fx.reviews.startRenewal(id));
        QualificationApplication renewal = started.view().application();
        assertThat(renewal.type()).isEqualTo(ApplicationType.RENEWAL);
        assertThat(renewal.status()).isEqualTo(ApplicationStatus.PENDING_FIRST);
        assertThat(renewal.submittedBy()).isEqualTo(FIRST_REVIEWER);
        assertThat(started.view().categories()).extracting(ApplicationCategory::categoryCode)
                .containsExactlyInAnyOrder(STEEL, NS);
        assertThat(started.view().brands()).hasSize(1);
        assertThat(started.view().materials()).hasSize(5).allMatch(m -> m.verdict() == null);
        assertThat(started.qualification().status()).isEqualTo(QualificationStatus.EXPIRED);
        assertThat(started.records().get(0).step()).isEqualTo(RecordStep.RENEWAL_START);
        assertThat(fx.notifications.of(NotifyEvent.OP_PENDING_REVIEW)).hasSize(1);

        LocalDate newValidTo = fx.today().plusYears(1);
        fx.firstReview(renewal.applicationId(), FIRST_REVIEWER, fx.passCommand(renewal.applicationId(), newValidTo));
        // 审到一半资格仍是已到期，没有有效资格
        assertThat(fx.scope.qualified(ent)).isFalse();
        ApplicationDetail passed = fx.secondPass(renewal.applicationId());
        assertThat(passed.qualification().status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(passed.qualification().validTo()).isEqualTo(newValidTo);
        assertThat(passed.records().get(0).fromStatus()).isEqualTo(QualificationStatus.EXPIRED);
        assertThat(passed.view().brands()).allMatch(ApplicationBrand::registered);
        assertThat(fx.scope.qualified(ent)).isTrue();
        assertThat(fx.scope.categoryCodesOfEnterprise(ent)).containsExactlyInAnyOrder(STEEL, NS);
    }

    @Test
    void 到期复核_在审时资格被撤销_到期复核一并结束_已暂停的资格到期复核通不过() {
        long ent = fx.approved(STEEL);
        long id = fx.qualification(ent).qualificationId();
        fx.clock.advance(Duration.ofDays(remaining(fx.qualification(ent).validTo()) - 10));
        long renewal = fx.submit(ent, STEEL).application().application().applicationId();
        fx.firstReview(renewal, FIRST_REVIEWER, fx.passCommand(renewal, fx.today().plusYears(1)));

        // 暂停以后到期复核通不过，要先恢复
        as(operator(FIRST_REVIEWER), () -> fx.reviews.suspend(id, SuspendReason.OTHER, "核查中"));
        assertError(() -> fx.secondPass(renewal), QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
        assertThat(fx.application(renewal).status()).isEqualTo(ApplicationStatus.PENDING_SECOND);

        as(operator(FIRST_REVIEWER), () -> fx.reviews.proposeRevoke(id, SuspendReason.FALSE_DECLARATION, "申报不实"));
        as(operator(SECOND_REVIEWER), () -> fx.reviews.decideRevoke(id, true, null));
        QualificationApplication closed = fx.application(renewal);
        assertThat(closed.status()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(closed.reviewNote()).isEqualTo("资格已被撤销，到期复核不再继续");
        assertThat(closed.decidedAt()).isNotNull();
        assertError(() -> fx.secondPass(renewal), QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
        assertThat(fx.qualification(ent).status()).isEqualTo(QualificationStatus.REVOKED);
    }

    @Test
    void 记录_每一步都有一条_全部资格的记录能翻页_新的在前() {
        long a = fx.approved(STEEL);
        long b = fx.approved(NS);
        long idA = fx.qualification(a).qualificationId();
        as(operator(FIRST_REVIEWER), () -> fx.reviews.suspend(idA, SuspendReason.OTHER, "核查"));
        as(operator(FIRST_REVIEWER), () -> fx.reviews.resume(idA, "核查完毕"));
        // 两家各三条（提交、初审、复核），加暂停、恢复
        List<ReviewRecord> all = new java.util.ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            String at = cursor;
            var page = call(operator(SECOND_REVIEWER), () -> fx.reviews.records(at, 3));
            all.addAll(page.items());
            cursor = page.nextCursor();
            pages++;
        } while (cursor != null);
        assertThat(pages).isEqualTo(3);
        assertThat(all).hasSize(8);
        assertThat(all).extracting(ReviewRecord::recordId).isSortedAccordingTo(java.util.Comparator.reverseOrder());
        assertThat(all.get(0).step()).isEqualTo(RecordStep.RESUME);
        assertThat(all.get(0).basis()).isEqualTo("核查完毕");
        assertThat(all).filteredOn(r -> r.enterpriseId() == b).hasSize(3);
        // 一页的条数由接口层校验，服务里超出范围直接拒绝
        as(operator(SECOND_REVIEWER), () -> {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> fx.reviews.records(null, 0))
                    .isInstanceOf(IllegalArgumentException.class);
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> fx.reviews.records(null, 101))
                    .isInstanceOf(IllegalArgumentException.class);
        });
    }

    private long remaining(LocalDate validTo) {
        return java.time.temporal.ChronoUnit.DAYS.between(fx.today(), validTo);
    }
}
