package com.sdp.enterprise.qualification;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.platform;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static com.sdp.enterprise.qualification.QualificationFixture.FIRST_REVIEWER;
import static com.sdp.enterprise.qualification.QualificationFixture.NS;
import static com.sdp.enterprise.qualification.QualificationFixture.PIPE;
import static com.sdp.enterprise.qualification.QualificationFixture.SECOND_REVIEWER;
import static com.sdp.enterprise.qualification.QualificationFixture.STEEL;
import static com.sdp.enterprise.qualification.QualificationFixture.call;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.auth.Role;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.enterprise.qualification.FirstReviewCommand.CategoryConclusion;
import com.sdp.enterprise.qualification.QualificationOpsViews.ApplicationDetail;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredMaterial;
import com.sdp.enterprise.qualification.QualificationView.SubmitKind;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.certification.CertificationStatus;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 一份资格从申请到通过的全过程（SM-01 审核那一半的每条转换），连真的 TiDB（it_qual_lc_ 临时表）。
 */
class QualificationLifecycleIT {

    private static QualificationItDb db;
    private QualificationFixture fx;

    @BeforeAll
    static void createTables() {
        db = QualificationItDb.create("it_qual_lc_");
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

    // ---------------------------------------------------------------- 提交

    @Test
    void 没有申请过_看到的是未申请_可以提交_有大类品名和材料清单可选() {
        long ent = fx.newCertified();
        QualificationView view = fx.mine(ent);
        assertThat(view.status()).isEqualTo(QualificationStatus.NONE);
        assertThat(view.qualification()).isNull();
        assertThat(view.application()).isNull();
        assertThat(view.submitKind()).isEqualTo(SubmitKind.FIRST);
        assertThat(view.categories()).isEmpty();

        QualificationOptions options = call(upstreamAdmin(ent), fx.applications::options);
        assertThat(options.categories()).hasSize(9);
        assertThat(options.items()).hasSize(8).allMatch(MaterialItem::enabled);
    }

    @Test
    void 提交申请_未申请到待初审_申报内容原样记下_有记录有留痕_通知运营待初审() {
        long ent = fx.newCertified();
        QualificationView view = fx.submit(ent, STEEL, NS);

        assertThat(view.status()).isEqualTo(QualificationStatus.PENDING_FIRST);
        assertThat(view.submitKind()).isNull();
        QualificationApplication application = view.application().application();
        assertThat(application.status()).isEqualTo(ApplicationStatus.PENDING_FIRST);
        assertThat(application.type()).isEqualTo(ApplicationType.FIRST);
        assertThat(application.submitSeq()).isEqualTo(1);
        assertThat(application.hasSteel()).isTrue();
        assertThat(application.hasNonSteel()).isTrue();
        assertThat(application.enterpriseName()).isEqualTo("测试企业" + ent);
        assertThat(application.applicationNo()).startsWith("QA-20261130-");
        assertThat(application.affiliates()).containsExactly("关联企业" + ent);
        assertThat(view.application().categories()).extracting(ApplicationCategory::categoryCode)
                .containsExactlyInAnyOrder(STEEL, NS);
        assertThat(view.application().brands()).extracting(ApplicationBrand::brandName)
                .containsExactly("品牌" + ent);
        assertThat(view.application().materials()).hasSize(5);
        assertThat(view.records()).hasSize(1);
        ReviewRecord record = view.records().get(0);
        assertThat(record.step()).isEqualTo(RecordStep.SUBMIT);
        assertThat(record.fromStatus()).isNull();
        assertThat(record.toStatus()).isEqualTo(QualificationStatus.PENDING_FIRST);
        assertThat(record.actor()).isEqualTo(QualificationActor.ENTERPRISE_ADMIN);

        MillQualification stored = fx.qualification(ent);
        assertThat(stored.status()).isEqualTo(QualificationStatus.PENDING_FIRST);
        assertThat(stored.currentApplicationId()).isEqualTo(application.applicationId());
        assertThat(stored.validTo()).isNull();

        // 留痕是先记“开始”、做完再记“成功”，一次操作两行
        assertThat(fx.audit.of(AuditAction.QUALIFICATION_SUBMIT)).hasSize(2);
        assertThat(fx.captured.last().after()).containsEntry("资格状态", "PENDING_FIRST");
        assertThat(fx.notifications.of(NotifyEvent.OP_PENDING_REVIEW)).hasSize(1);
        assertThat(fx.notifications.of(NotifyEvent.OP_PENDING_REVIEW).get(0).variables())
                .containsEntry("item", "资格初审");
    }

    @Test
    void 提交_只有企业管理员能提交_别的角色能看不能提交_下游的人不能用() {
        long ent = fx.newCertified();
        QualificationSubmission submission = fx.submission(ent, STEEL);
        as(new com.sdp.common.context.CurrentUser(ent * 10 + 4, ent, com.sdp.common.context.PortalSide.UPSTREAM,
                java.util.Set.of(Role.UP_ANALYST.code()), "up-analyst", "数据分析员"), () -> {
                    assertThat(fx.applications.mine().status()).isEqualTo(QualificationStatus.NONE);
                    assertError(() -> fx.applications.submit(submission), CommonErrorCode.FORBIDDEN);
                    assertError(() -> fx.applications.upload("a.pdf", "application/pdf", pdf()),
                            CommonErrorCode.FORBIDDEN);
                });
        as(downstreamAdmin(ent), () -> assertError(fx.applications::mine, CommonErrorCode.FORBIDDEN));
        as(operator(FIRST_REVIEWER), () -> assertError(fx.applications::mine, CommonErrorCode.FORBIDDEN));
        assertThat(fx.qualifications.findByEnterprise(ent)).isEmpty();
    }

    @Test
    void 提交_待初审待复核时不能再提交_3753() {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, STEEL).application().application().applicationId();
        QualificationSubmission again = fx.submission(ent, STEEL);
        as(upstreamAdmin(ent), () -> assertError(() -> fx.applications.submit(again),
                QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED));
        fx.firstPass(applicationId);
        as(upstreamAdmin(ent), () -> assertError(() -> fx.applications.submit(again),
                QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED));
        assertThat(fx.application(applicationId).submitSeq()).isEqualTo(1);
    }

    @Test
    void 提交_申报内容不对时什么都不写() {
        long ent = fx.newCertified();
        QualificationSubmission ok = fx.submission(ent, STEEL, NS);
        // 两个大类只交一个大类的自产证明
        List<DeclaredMaterial> fewer = new ArrayList<>(ok.materials());
        fewer.remove(fewer.size() - 1);
        QualificationSubmission missing = new QualificationSubmission(ok.categories(), ok.brands(), fewer,
                ok.affiliates(), true);
        as(upstreamAdmin(ent), () -> assertError(() -> fx.applications.submit(missing),
                QualificationErrorCode.QUALIFICATION_MATERIAL_MISSING));
        // 用了别的企业上传的材料
        long other = fx.newCertified();
        List<DeclaredMaterial> foreign = new ArrayList<>(ok.materials());
        foreign.set(0, new DeclaredMaterial(fx.upload(other), QualificationFixture.ITEM_LICENSE, null));
        as(upstreamAdmin(ent), () -> assertError(() -> fx.applications.submit(new QualificationSubmission(
                ok.categories(), ok.brands(), foreign, ok.affiliates(), true)),
                QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID));
        assertThat(fx.qualifications.findByEnterprise(ent)).isEmpty();
        assertThat(count(db.tables().application())).isZero();
        assertThat(count(db.tables().declared())).isZero();
    }

    @Test
    void 提交_认证服务查不到这家企业_3281() {
        long ent = 9_520_050L;
        QualificationSubmission submission = fx.submission(ent, STEEL);
        as(upstreamAdmin(ent), () -> assertError(() -> fx.applications.submit(submission),
                PortErrorCode.ENTERPRISE_NOT_CERTIFIED));
    }

    @Test
    void 上传_空的太大的类型不允许的内容对不上的都不收_3767_没有对象存储_5002() {
        long ent = fx.newCertified();
        as(upstreamAdmin(ent), () -> {
            assertError(() -> fx.applications.upload("a.pdf", "application/pdf", new byte[0]),
                    QualificationErrorCode.QUALIFICATION_MATERIAL_FILE_INVALID);
            assertError(() -> fx.applications.upload("a.exe", "application/x-msdownload", pdf()),
                    QualificationErrorCode.QUALIFICATION_MATERIAL_FILE_INVALID);
            assertError(() -> fx.applications.upload("a.png", "image/png", pdf()),
                    QualificationErrorCode.QUALIFICATION_MATERIAL_FILE_INVALID);
            assertError(() -> fx.applications.upload("  ", "application/pdf", pdf()),
                    QualificationErrorCode.QUALIFICATION_MATERIAL_FILE_INVALID);
            fx.properties.setMaterialMaxBytes(8);
            assertError(() -> fx.applications.upload("a.pdf", "application/pdf", pdf()),
                    QualificationErrorCode.QUALIFICATION_MATERIAL_FILE_INVALID);
            fx.properties.setMaterialMaxBytes(1024);
            QualificationMaterial stored = fx.applications.upload("C:\\证照\\营业执照.pdf", "Application/PDF", pdf());
            assertThat(stored.fileName()).isEqualTo("营业执照.pdf");
            assertThat(stored.contentType()).isEqualTo("application/pdf");
            assertThat(stored.sizeBytes()).isEqualTo(pdf().length);
            assertThat(stored.objectKey()).isEqualTo("qualification/" + ent + "/" + stored.materialId());
            fx.storage.set(Optional.empty());
            assertError(() -> fx.applications.upload("a.pdf", "application/pdf", pdf()),
                    CommonErrorCode.SERVICE_UNAVAILABLE);
        });
    }

    // ---------------------------------------------------------------- 初审

    @Test
    void 初审_要求补充_待初审到待补充_企业重新提交回到待初审_申报内容换成新的() {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, STEEL).application().application().applicationId();
        fx.notifications.clear();

        ApplicationDetail detail = fx.firstReview(applicationId, FIRST_REVIEWER,
                new FirstReviewCommand(ReviewResult.SUPPLEMENT, "请补充近一年的质量证明书", null, null, null, null,
                        null, null));
        assertThat(detail.view().application().status()).isEqualTo(ApplicationStatus.SUPPLEMENT);
        assertThat(detail.qualification().status()).isEqualTo(QualificationStatus.SUPPLEMENT);
        assertThat(detail.view().application().reviewNote()).isEqualTo("请补充近一年的质量证明书");
        assertThat(fx.notifications.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT)).hasSize(1);
        assertThat(fx.notifications.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT).get(0).variables())
                .containsEntry("result", "要求补充");
        assertThat(fx.notifications.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT).get(0).enterpriseId())
                .isEqualTo(ent);

        // 待补充的申请运营不能审
        assertError(() -> fx.firstPass(applicationId), QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);

        QualificationView mine = fx.mine(ent);
        assertThat(mine.submitKind()).isEqualTo(SubmitKind.SUPPLEMENT);
        assertThat(mine.application().application().reviewNote()).isEqualTo("请补充近一年的质量证明书");

        fx.clock.advance(Duration.ofHours(2));
        QualificationView after = fx.submit(ent, STEEL, PIPE);
        assertThat(after.status()).isEqualTo(QualificationStatus.PENDING_FIRST);
        QualificationApplication resubmitted = after.application().application();
        assertThat(resubmitted.applicationId()).isEqualTo(applicationId);
        assertThat(resubmitted.submitSeq()).isEqualTo(2);
        assertThat(resubmitted.status()).isEqualTo(ApplicationStatus.PENDING_FIRST);
        assertThat(resubmitted.submittedAt()).isAfter(resubmitted.firstSubmittedAt());
        assertThat(after.application().categories()).extracting(ApplicationCategory::categoryCode)
                .containsExactlyInAnyOrder(STEEL, PIPE);
        assertThat(after.records()).extracting(ReviewRecord::step).containsExactly(RecordStep.SUBMIT,
                RecordStep.FIRST_REVIEW, RecordStep.SUBMIT);
        // 上一次申报的内容还在库里，按提交次数分开
        assertThat(fx.applicationStore.categories(applicationId, 1)).hasSize(1);
        assertThat(fx.applicationStore.categories(applicationId, 2)).hasSize(2);
    }

    @Test
    void 初审_驳回_待初审到已驳回_依据必填_企业可以重新申请_是一份新的申请() {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, STEEL).application().application().applicationId();
        assertError(() -> fx.firstReview(applicationId, FIRST_REVIEWER,
                new FirstReviewCommand(ReviewResult.REJECT, " ", null, null, null, null, null, null)),
                QualificationErrorCode.QUALIFICATION_BASIS_REQUIRED);
        // 复核退回这个结论初审不能给
        assertError(() -> fx.firstReview(applicationId, FIRST_REVIEWER,
                new FirstReviewCommand(ReviewResult.RETURN, "x", null, null, null, null, null, null)),
                CommonErrorCode.INVALID_FIELD_FORMAT);

        ApplicationDetail detail = fx.firstReview(applicationId, FIRST_REVIEWER,
                new FirstReviewCommand(ReviewResult.REJECT, "经营范围不含生产制造", null, null, null, null, null, null));
        assertThat(detail.view().application().status()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(detail.view().application().decidedAt()).isNotNull();
        assertThat(detail.qualification().status()).isEqualTo(QualificationStatus.REJECTED);
        assertThat(detail.qualification().statusNote()).isEqualTo("经营范围不含生产制造");
        assertThat(fx.audit.of(AuditAction.QUALIFICATION_REVIEW)).hasSize(2);

        QualificationView mine = fx.mine(ent);
        assertThat(mine.submitKind()).isEqualTo(SubmitKind.REAPPLY);
        QualificationView again = fx.submit(ent, STEEL);
        assertThat(again.status()).isEqualTo(QualificationStatus.PENDING_FIRST);
        assertThat(again.application().application().applicationId()).isNotEqualTo(applicationId);
        assertThat(again.application().application().type()).isEqualTo(ApplicationType.FIRST);
        assertThat(again.qualification().qualificationId()).isEqualTo(detail.qualification().qualificationId());
        assertThat(again.qualification().statusNote()).isNull();
        assertThat(count(db.tables().qualification())).isEqualTo(1);
    }

    @Test
    void 初审_通过的条件不满足_3762_说明差什么_什么都不改() {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, STEEL, NS).application().application().applicationId();
        FirstReviewCommand full = fx.passCommand(applicationId, fx.today().plusYears(1));
        FirstReviewCommand noChecks = new FirstReviewCommand(ReviewResult.PASS, full.basis(), Map.of(),
                full.materials(), full.categories(), full.brands(), full.affiliates(), full.validTo());
        as(operator(FIRST_REVIEWER), () -> org.assertj.core.api.Assertions
                .assertThatThrownBy(() -> fx.reviews.firstReview(applicationId, noChecks))
                .hasMessageContaining("初审通过的条件还没有满足").hasMessageContaining(ReviewCheck.values()[0].label()));
        FirstReviewCommand pastDate = new FirstReviewCommand(ReviewResult.PASS, full.basis(), full.checks(),
                full.materials(), full.categories(), full.brands(), full.affiliates(), fx.today());
        assertError(() -> fx.firstReview(applicationId, FIRST_REVIEWER, pastDate),
                QualificationErrorCode.QUALIFICATION_REVIEW_INCOMPLETE);
        assertThat(fx.application(applicationId).status()).isEqualTo(ApplicationStatus.PENDING_FIRST);
        assertThat(fx.application(applicationId).firstReviewerId()).isNull();
    }

    @Test
    void 初审_通过_待初审到待复核_逐项结论都记下_通知运营待复核_企业此时不收通知() {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, STEEL, NS).application().application().applicationId();
        fx.notifications.clear();
        FirstReviewCommand full = fx.passCommand(applicationId, fx.today().plusYears(1));
        // 申报多于能证明的，只登记能证明的部分：配套辅材不登记
        List<CategoryConclusion> conclusions = full.categories().stream()
                .map(c -> c.categoryCode().equals(NS)
                        ? new CategoryConclusion(NS, CategoryDecision.NOT_REGISTER, List.of()) : c)
                .toList();
        ApplicationDetail detail = fx.firstReview(applicationId, FIRST_REVIEWER, new FirstReviewCommand(
                ReviewResult.PASS, full.basis(), full.checks(), full.materials(), conclusions, full.brands(),
                List.of("核对后的关联企业"), full.validTo()));

        QualificationApplication application = detail.view().application();
        assertThat(application.status()).isEqualTo(ApplicationStatus.PENDING_SECOND);
        assertThat(application.firstReviewerId()).isEqualTo(FIRST_REVIEWER);
        assertThat(application.grantedValidTo()).isEqualTo(fx.today().plusYears(1));
        assertThat(application.registeredAffiliates()).containsExactly("核对后的关联企业");
        assertThat(application.reviewChecks()).hasSize(ReviewCheck.values().length).containsValue(true)
                .doesNotContainValue(false);
        assertThat(detail.qualification().status()).isEqualTo(QualificationStatus.PENDING_SECOND);
        assertThat(detail.view().categories()).filteredOn(ApplicationCategory::registered)
                .extracting(ApplicationCategory::categoryCode).containsExactly(STEEL);
        assertThat(detail.view().materials()).allMatch(m -> m.verdict() == MaterialVerdict.MATCHED);
        assertThat(detail.view().brands()).allMatch(b -> Boolean.TRUE.equals(b.linkDecision()));
        // 还没有复核：没有登记任何资格大类，品牌也还没有登记
        assertThat(detail.registered()).isEmpty();
        assertThat(detail.view().brands()).noneMatch(ApplicationBrand::registered);

        assertThat(fx.notifications.of(NotifyEvent.OP_PENDING_REVIEW)).hasSize(1);
        assertThat(fx.notifications.of(NotifyEvent.OP_PENDING_REVIEW).get(0).variables())
                .containsEntry("item", "资格复核");
        assertThat(fx.notifications.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT)).isEmpty();
    }

    // ---------------------------------------------------------------- 复核

    @Test
    void 复核_复核人不能是初审人_3763_什么都不改() {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, STEEL).application().application().applicationId();
        fx.firstPass(applicationId);
        for (ReviewResult result : List.of(ReviewResult.PASS, ReviewResult.REJECT, ReviewResult.RETURN)) {
            assertError(() -> fx.secondReview(applicationId, FIRST_REVIEWER, result, "同一个人"),
                    QualificationErrorCode.QUALIFICATION_SECOND_REVIEWER_SAME);
        }
        assertThat(fx.application(applicationId).status()).isEqualTo(ApplicationStatus.PENDING_SECOND);
        assertThat(fx.qualification(ent).status()).isEqualTo(QualificationStatus.PENDING_SECOND);
    }

    @Test
    void 复核_待初审的申请不能复核_依据必填_要求补充不是复核能给的结论() {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, STEEL).application().application().applicationId();
        assertError(() -> fx.secondPass(applicationId), QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
        fx.firstPass(applicationId);
        assertError(() -> fx.secondReview(applicationId, SECOND_REVIEWER, ReviewResult.PASS, null),
                QualificationErrorCode.QUALIFICATION_BASIS_REQUIRED);
        assertError(() -> fx.secondReview(applicationId, SECOND_REVIEWER, ReviewResult.SUPPLEMENT, "x"),
                CommonErrorCode.INVALID_FIELD_FORMAT);
    }

    @Test
    void 复核_通过_待复核到已通过_登记资格大类品牌关联企业和有效期_建上游档案_通知企业() {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, STEEL, NS).application().application().applicationId();
        fx.firstPass(applicationId);
        fx.notifications.clear();
        fx.clock.advance(Duration.ofHours(3));
        ApplicationDetail detail = fx.secondPass(applicationId);

        QualificationApplication application = detail.view().application();
        assertThat(application.status()).isEqualTo(ApplicationStatus.APPROVED);
        assertThat(application.secondReviewerId()).isEqualTo(SECOND_REVIEWER);
        assertThat(application.firstReviewerId()).isEqualTo(FIRST_REVIEWER);
        assertThat(application.decidedAt()).isNotNull();
        MillQualification qualification = detail.qualification();
        assertThat(qualification.status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(qualification.validFrom()).isEqualTo(fx.today());
        assertThat(qualification.validTo()).isEqualTo(fx.today().plusYears(1));
        assertThat(qualification.hasSteel()).isTrue();
        assertThat(qualification.hasNonSteel()).isTrue();
        assertThat(qualification.affiliates()).containsExactly("关联企业" + ent);
        assertThat(detail.registered()).extracting(RegisteredCategory::categoryCode)
                .containsExactlyInAnyOrder(STEEL, NS);
        assertThat(detail.registered()).allMatch(c -> c.active() && c.validTo().equals(qualification.validTo())
                && c.sourceApplicationId() == applicationId && !c.productIds().isEmpty());
        assertThat(detail.view().brands()).allMatch(ApplicationBrand::registered);
        assertThat(detail.records()).extracting(ReviewRecord::step).containsExactly(RecordStep.SECOND_REVIEW,
                RecordStep.FIRST_REVIEW, RecordStep.SUBMIT);
        assertThat(detail.records().get(0).operatorId()).isEqualTo(SECOND_REVIEWER);
        assertThat(detail.records().get(0).toStatus()).isEqualTo(QualificationStatus.APPROVED);

        // 企业有了上游身份的档案
        assertThat(fx.profiles.find(ent)).isPresent();
        assertThat(fx.profiles.find(ent).orElseThrow().upstream()).isTrue();

        assertThat(fx.notifications.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT)).hasSize(1);
        assertThat(fx.notifications.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT).get(0).variables())
                .containsEntry("result", "通过");
        assertThat(fx.captured.last().after()).containsEntry("资格状态", "APPROVED");

        // 厂家自己看：已通过、有登记的大类和品牌、离到期还远不能提交
        QualificationView mine = fx.mine(ent);
        assertThat(mine.status()).isEqualTo(QualificationStatus.APPROVED);
        assertThat(mine.categories()).hasSize(2);
        assertThat(mine.brands()).hasSize(1);
        assertThat(mine.submitKind()).isNull();
        assertThat(mine.remainingDays()).isEqualTo(365);
        // 已通过的申请不能再审
        assertError(() -> fx.secondPass(applicationId), QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED);
    }

    @Test
    void 复核_退回初审_待复核到待初审_初审人重新审_通知运营待初审() {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, STEEL).application().application().applicationId();
        fx.firstPass(applicationId);
        fx.notifications.clear();
        ApplicationDetail detail = fx.secondReview(applicationId, SECOND_REVIEWER, ReviewResult.RETURN,
                "有效期至拟定得太长");
        assertThat(detail.view().application().status()).isEqualTo(ApplicationStatus.PENDING_FIRST);
        assertThat(detail.qualification().status()).isEqualTo(QualificationStatus.PENDING_FIRST);
        assertThat(detail.view().application().reviewNote()).isEqualTo("有效期至拟定得太长");
        assertThat(fx.notifications.of(NotifyEvent.OP_PENDING_REVIEW)).hasSize(1);
        assertThat(fx.notifications.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT)).isEmpty();
        // 重新初审、再复核
        fx.firstReview(applicationId, FIRST_REVIEWER, fx.passCommand(applicationId, fx.today().plusMonths(6)));
        ApplicationDetail passed = fx.secondPass(applicationId);
        assertThat(passed.qualification().validTo()).isEqualTo(fx.today().plusMonths(6));
    }

    @Test
    void 复核_驳回_待复核到已驳回_通知企业_不登记任何东西() {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, STEEL).application().application().applicationId();
        fx.firstPass(applicationId);
        fx.notifications.clear();
        ApplicationDetail detail = fx.secondReview(applicationId, SECOND_REVIEWER, ReviewResult.REJECT, "材料存疑");
        assertThat(detail.view().application().status()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(detail.qualification().status()).isEqualTo(QualificationStatus.REJECTED);
        assertThat(detail.qualification().validTo()).isNull();
        assertThat(detail.registered()).isEmpty();
        assertThat(fx.profiles.find(ent)).isEmpty();
        assertThat(fx.notifications.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT).get(0).variables())
                .containsEntry("result", "驳回");
    }

    @Test
    void 复核_通过时初审拟定的有效期已经过了_3765_企业认证没有通过_3281() {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, STEEL).application().application().applicationId();
        fx.firstReview(applicationId, FIRST_REVIEWER, fx.passCommand(applicationId, fx.today().plusDays(1)));
        fx.clock.advance(Duration.ofDays(2));
        assertError(() -> fx.secondPass(applicationId), QualificationErrorCode.QUALIFICATION_VALID_TO_INVALID);

        long ent2 = fx.newCertified();
        long applicationId2 = fx.submit(ent2, STEEL).application().application().applicationId();
        fx.firstPass(applicationId2);
        fx.certification.put(ent2, "测试企业" + ent2, com.sdp.enterprise.EnterpriseTestKit.creditCode(ent2),
                CertificationStatus.IN_REVIEW);
        assertError(() -> fx.secondPass(applicationId2), PortErrorCode.ENTERPRISE_NOT_CERTIFIED);
        assertThat(fx.qualification(ent2).status()).isEqualTo(QualificationStatus.PENDING_SECOND);
    }

    @Test
    void 品牌冲突_同名并且适用的大类有重叠的品牌已经登记在别家名下_复核通过不了_3764_详情里有提示() {
        long first = fx.newCertified();
        long firstApplication = fx.submit(first, fx.branded(first, "华固", STEEL)).application().application()
                .applicationId();
        fx.firstPass(firstApplication);
        fx.secondPass(firstApplication);

        // 另一家申报同名品牌、同一个大类
        long second = fx.newCertified();
        long secondApplication = fx.submit(second, fx.branded(second, " 华 固 ", STEEL)).application()
                .application().applicationId();
        ApplicationDetail detail = fx.detail(secondApplication);
        assertThat(detail.brandClashes()).hasSize(1).containsValue("测试企业" + first);
        assertThat(detail.hints()).anyMatch(hint -> hint.contains("华固") || hint.contains("品牌"));
        fx.firstPass(secondApplication);
        assertError(() -> fx.secondPass(secondApplication), QualificationErrorCode.QUALIFICATION_BRAND_CONFLICT);
        assertThat(fx.qualification(second).status()).isEqualTo(QualificationStatus.PENDING_SECOND);

        // 同名但是大类不重叠：不算冲突
        long third = fx.newCertified();
        long thirdApplication = fx.submit(third, fx.branded(third, "华固", NS)).application().application()
                .applicationId();
        assertThat(fx.detail(thirdApplication).brandClashes()).isEmpty();
        fx.firstPass(thirdApplication);
        assertThat(fx.secondPass(thirdApplication).qualification().status())
                .isEqualTo(QualificationStatus.APPROVED);
    }

    @Test
    void 审核_只有运营和超级管理员能审_别的平台角色看不了_企业的人看不了() {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, STEEL).application().application().applicationId();
        as(upstreamAdmin(ent), () -> assertError(() -> fx.reviews.detail(applicationId), CommonErrorCode.FORBIDDEN));
        as(platform(601, Role.OP_AUDITOR), () -> {
            assertError(() -> fx.reviews.detail(applicationId), CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.reviews.page(null, null, null, null, null, 20), CommonErrorCode.FORBIDDEN);
        });
        FirstReviewCommand command = fx.passCommand(applicationId, fx.today().plusYears(1));
        as(platform(602, Role.OP_SUPER), () -> assertThat(fx.reviews.firstReview(applicationId, command)
                .view().application().status()).isEqualTo(ApplicationStatus.PENDING_SECOND));
        as(operator(FIRST_REVIEWER), () -> assertError(() -> fx.reviews.detail(987654321L),
                QualificationErrorCode.QUALIFICATION_APPLICATION_NOT_FOUND));
    }

    @Test
    void 看材料_给限时地址_留痕_不是这份申请用到的材料不给_3758() {
        long ent = fx.newCertified();
        QualificationView view = fx.submit(ent, STEEL);
        long applicationId = view.application().application().applicationId();
        long materialId = view.application().materials().get(0).materialId();
        long unused = fx.upload(ent);
        as(operator(FIRST_REVIEWER), () -> {
            assertThat(fx.reviews.materialLink(applicationId, materialId).url()).isNotNull();
            assertError(() -> fx.reviews.materialLink(applicationId, unused),
                    QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID);
        });
        assertThat(fx.audit.of(AuditAction.DATA_QUERY)).isNotEmpty();
    }

    @Test
    void 并发_两个运营同时初审同一份申请_只有一个成功_另一个报3754或3753() throws Exception {
        long ent = fx.newCertified();
        long applicationId = fx.submit(ent, STEEL).application().application().applicationId();
        FirstReviewCommand pass = fx.passCommand(applicationId, fx.today().plusYears(1));
        FirstReviewCommand reject = new FirstReviewCommand(ReviewResult.REJECT, "不符合", null, null, null, null, null,
                null);
        List<Throwable> errors = java.util.Collections.synchronizedList(new ArrayList<>());
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        Thread a = new Thread(() -> attempt(start, errors, 511, applicationId, pass));
        Thread b = new Thread(() -> attempt(start, errors, 512, applicationId, reject));
        a.start();
        b.start();
        start.countDown();
        a.join();
        b.join();
        assertThat(errors).hasSize(1);
        assertThat(errors.get(0)).isInstanceOfSatisfying(com.sdp.common.error.BizException.class,
                e -> assertThat(e.errorCode()).isIn(QualificationErrorCode.QUALIFICATION_STATUS_CONFLICT,
                        QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED));
        QualificationApplication application = fx.application(applicationId);
        assertThat(application.status().sameAs()).isEqualTo(fx.qualification(ent).status());
        assertThat(count(db.tables().review())).isEqualTo(2);
    }

    private void attempt(java.util.concurrent.CountDownLatch start, List<Throwable> errors, long operatorId,
            long applicationId, FirstReviewCommand command) {
        try {
            start.await();
            fx.firstReview(applicationId, operatorId, command);
        } catch (Throwable e) {
            errors.add(e);
        }
    }

    private static byte[] pdf() {
        return "%PDF-1.4 x".getBytes(StandardCharsets.UTF_8);
    }

    private static long count(String table) {
        Long count = db.admin().queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0 : count;
    }
}
