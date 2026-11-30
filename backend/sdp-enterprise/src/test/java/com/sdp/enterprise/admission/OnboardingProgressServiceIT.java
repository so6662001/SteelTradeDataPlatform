package com.sdp.enterprise.admission;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.downstream;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static com.sdp.enterprise.admission.AdmissionFixture.NS_ACCEPTED;
import static com.sdp.enterprise.admission.AdmissionFixture.STEEL;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.auth.Role;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 入驻步骤进度在真的 TiDB 上：有哪几步、每一步什么时候开始和完成、重复标不改时间、
 * 准入通过以前后面的步骤标不了、谁能看。表是照迁移脚本建的临时表（it_adm_onb_ 开头）。
 */
@SdpIntegrationTest
class OnboardingProgressServiceIT {

    private static AdmissionItDb db;

    private AdmissionFixture fx;

    @BeforeAll
    static void createTables() {
        db = AdmissionItDb.create("it_adm_onb_");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        fx = new AdmissionFixture(db);
        fx.publishAgreement(AdmissionFixture.VERSION_1, fx.now().minusDays(1));
    }

    private long approved(String... codes) {
        long enterpriseId = fx.newCertified();
        long applicationId = fx.submit(enterpriseId, codes).application().applicationId();
        fx.confirmAgreement(enterpriseId);
        fx.review(applicationId, AdmissionConclusion.APPROVE);
        return enterpriseId;
    }

    @Test
    void 什么都还没办的企业_八步都是未开始_没有确认带动关系这一步() {
        long enterpriseId = fx.newCertified();

        OnboardingProgress progress = fx.onboarding.of(enterpriseId);

        assertThat(progress.admissionStatus()).isNull();
        assertThat(progress.nonSteelOnly()).isFalse();
        assertThat(progress.steps().stream().map(OnboardingStepState::step).toList()).containsExactly(
                OnboardingStep.CERTIFICATION, OnboardingStep.AGREEMENT, OnboardingStep.UPLOAD_SETTINGS,
                OnboardingStep.APP_KEY, OnboardingStep.SANDBOX, OnboardingStep.UPLOAD_RULES, OnboardingStep.MAPPING,
                OnboardingStep.FIRST_UPLOAD);
        assertThat(progress.steps()).allSatisfy(step -> {
            assertThat(step.status()).isEqualTo(OnboardingStepStatus.TODO);
            assertThat(step.startedAt()).isNull();
            assertThat(step.completedAt()).isNull();
        });
        assertThat(progress.doneCount()).isZero();
        assertThat(progress.totalCount()).isEqualTo(8);
    }

    @Test
    void 经厂家邀请入驻的_开头多一步确认带动关系_一共九步() {
        long enterpriseId = fx.newCertified();

        fx.onboarding.markCompleted(enterpriseId, OnboardingStep.REFERRAL_CONFIRM);

        OnboardingProgress progress = fx.onboarding.of(enterpriseId);
        assertThat(progress.steps().get(0).step()).isEqualTo(OnboardingStep.REFERRAL_CONFIRM);
        assertThat(progress.steps().get(0).status()).isEqualTo(OnboardingStepStatus.DONE);
        assertThat(progress.totalCount()).isEqualTo(9);
        assertThat(progress.doneCount()).isEqualTo(1);
    }

    @Test
    void 提交申请_确认协议_准入通过_前两步跟着走到完成() {
        long enterpriseId = fx.newCertified();
        LocalDateTime submittedAt = fx.now();
        long applicationId = fx.submit(enterpriseId, STEEL).application().applicationId();
        assertThat(fx.step(enterpriseId, OnboardingStep.CERTIFICATION).status())
                .isEqualTo(OnboardingStepStatus.DOING);
        assertThat(fx.step(enterpriseId, OnboardingStep.AGREEMENT).status()).isEqualTo(OnboardingStepStatus.TODO);

        fx.clock.advance(Duration.ofHours(2));
        fx.confirmAgreement(enterpriseId);
        assertThat(fx.step(enterpriseId, OnboardingStep.AGREEMENT).status()).isEqualTo(OnboardingStepStatus.DONE);
        assertThat(fx.onboarding.of(enterpriseId).doneCount()).isEqualTo(1);

        fx.clock.advance(Duration.ofHours(2));
        fx.review(applicationId, AdmissionConclusion.APPROVE);

        OnboardingProgress progress = fx.onboarding.of(enterpriseId);
        assertThat(progress.admissionStatus()).isEqualTo(AdmissionStatus.APPROVED);
        OnboardingStepState certification = fx.step(enterpriseId, OnboardingStep.CERTIFICATION);
        assertThat(certification.status()).isEqualTo(OnboardingStepStatus.DONE);
        assertThat(certification.startedAt()).isEqualTo(submittedAt);
        assertThat(certification.completedAt()).isEqualTo(fx.now());
        assertThat(progress.doneCount()).isEqualTo(2);
    }

    @Test
    void 退回补充和重新提交_企业认证一步一直是进行中_开始时间不改() {
        long enterpriseId = fx.newCertified();
        LocalDateTime firstSubmittedAt = fx.now();
        long applicationId = fx.submit(enterpriseId, STEEL).application().applicationId();
        fx.review(applicationId, AdmissionConclusion.RETURN, SupplementItem.OTHER);
        fx.clock.advance(Duration.ofDays(1));
        fx.submit(enterpriseId, STEEL);

        OnboardingStepState step = fx.step(enterpriseId, OnboardingStep.CERTIFICATION);
        assertThat(step.status()).isEqualTo(OnboardingStepStatus.DOING);
        assertThat(step.startedAt()).isEqualTo(firstSubmittedAt);
        assertThat(step.completedAt()).isNull();
    }

    @Test
    void 准入通过以前_后面的六步标不了_报3656_通过以后可以() {
        long enterpriseId = fx.newCertified();
        long applicationId = fx.submit(enterpriseId, STEEL).application().applicationId();
        List<OnboardingStep> later = List.of(OnboardingStep.UPLOAD_SETTINGS, OnboardingStep.APP_KEY,
                OnboardingStep.SANDBOX, OnboardingStep.UPLOAD_RULES, OnboardingStep.MAPPING,
                OnboardingStep.FIRST_UPLOAD);

        for (OnboardingStep step : later) {
            assertError(() -> fx.onboarding.markStarted(enterpriseId, step),
                    AdmissionErrorCode.ONBOARDING_STEP_NOT_AVAILABLE);
            assertError(() -> fx.onboarding.markCompleted(enterpriseId, step),
                    AdmissionErrorCode.ONBOARDING_STEP_NOT_AVAILABLE);
            assertError(() -> fx.onboarding.reopen(enterpriseId, step),
                    AdmissionErrorCode.ONBOARDING_STEP_NOT_AVAILABLE);
        }
        assertError(() -> fx.onboarding.markStarted(9_550_995L, OnboardingStep.APP_KEY),
                AdmissionErrorCode.ONBOARDING_STEP_NOT_AVAILABLE);
        assertThat(fx.steps.stepsOf(enterpriseId)).hasSize(1);

        fx.confirmAgreement(enterpriseId);
        fx.review(applicationId, AdmissionConclusion.APPROVE);
        for (OnboardingStep step : later) {
            fx.onboarding.markCompleted(enterpriseId, step);
        }
        OnboardingProgress progress = fx.onboarding.of(enterpriseId);
        assertThat(progress.doneCount()).isEqualTo(8);
        assertThat(progress.totalCount()).isEqualTo(8);
    }

    @Test
    void 标开始和标完成_重复标不改时间_完成以后再标开始不退回去() {
        long enterpriseId = approved(STEEL);
        LocalDateTime startedAt = fx.now();
        fx.onboarding.markStarted(enterpriseId, OnboardingStep.SANDBOX);
        fx.clock.advance(Duration.ofHours(1));
        fx.onboarding.markStarted(enterpriseId, OnboardingStep.SANDBOX);
        OnboardingStepState doing = fx.step(enterpriseId, OnboardingStep.SANDBOX);
        assertThat(doing.status()).isEqualTo(OnboardingStepStatus.DOING);
        assertThat(doing.startedAt()).isEqualTo(startedAt);

        LocalDateTime completedAt = fx.now();
        fx.onboarding.markCompleted(enterpriseId, OnboardingStep.SANDBOX);
        fx.clock.advance(Duration.ofHours(1));
        fx.onboarding.markCompleted(enterpriseId, OnboardingStep.SANDBOX);
        fx.onboarding.markStarted(enterpriseId, OnboardingStep.SANDBOX);

        OnboardingStepState done = fx.step(enterpriseId, OnboardingStep.SANDBOX);
        assertThat(done.status()).isEqualTo(OnboardingStepStatus.DONE);
        assertThat(done.startedAt()).isEqualTo(startedAt);
        assertThat(done.completedAt()).isEqualTo(completedAt);
    }

    @Test
    void 没开始过直接标完成_开始和完成是同一个时间() {
        long enterpriseId = approved(STEEL);

        fx.onboarding.markCompleted(enterpriseId, OnboardingStep.FIRST_UPLOAD);

        OnboardingStepState step = fx.step(enterpriseId, OnboardingStep.FIRST_UPLOAD);
        assertThat(step.status()).isEqualTo(OnboardingStepStatus.DONE);
        assertThat(step.startedAt()).isEqualTo(fx.now());
        assertThat(step.completedAt()).isEqualTo(fx.now());
    }

    @Test
    void 已完成的步骤又有事要办_放回进行中_开始时间不改_完成时间清掉_不是已完成的不动() {
        long enterpriseId = approved(STEEL);
        LocalDateTime startedAt = fx.now();
        fx.onboarding.markCompleted(enterpriseId, OnboardingStep.MAPPING);
        fx.clock.advance(Duration.ofDays(2));

        fx.onboarding.reopen(enterpriseId, OnboardingStep.MAPPING);
        fx.onboarding.reopen(enterpriseId, OnboardingStep.APP_KEY);

        OnboardingStepState mapping = fx.step(enterpriseId, OnboardingStep.MAPPING);
        assertThat(mapping.status()).isEqualTo(OnboardingStepStatus.DOING);
        assertThat(mapping.startedAt()).isEqualTo(startedAt);
        assertThat(mapping.completedAt()).isNull();
        assertThat(fx.step(enterpriseId, OnboardingStep.APP_KEY).status()).isEqualTo(OnboardingStepStatus.TODO);

        fx.onboarding.markCompleted(enterpriseId, OnboardingStep.MAPPING);
        assertThat(fx.step(enterpriseId, OnboardingStep.MAPPING).completedAt()).isEqualTo(fx.now());
    }

    @Test
    void 只经营非钢材的企业_进度上标出来_粒度与价格设置一步叫粒度设置() {
        long enterpriseId = approved(NS_ACCEPTED);

        OnboardingProgress progress = fx.onboarding.of(enterpriseId);

        assertThat(progress.nonSteelOnly()).isTrue();
        assertThat(progress.steps().stream().map(step -> step.step().title(progress.nonSteelOnly())).toList())
                .contains("粒度设置").doesNotContain("粒度与价格设置");
        assertThat(fx.onboarding.of(approved(STEEL)).steps().stream().map(step -> step.step().title(false)).toList())
                .contains("粒度与价格设置");
    }

    @Test
    void 下游四种角色都能看自己企业的进度_看到的是登录态里那家企业的() {
        long mine = approved(STEEL);
        long other = fx.newCertified();
        fx.onboarding.markCompleted(mine, OnboardingStep.APP_KEY);

        for (Role role : List.of(Role.DN_ADMIN, Role.DN_DATA, Role.DN_INTEGRATOR, Role.DN_READONLY)) {
            as(downstream(mine, role), () -> {
                OnboardingProgress progress = fx.onboarding.mine();
                assertThat(progress.enterpriseId()).isEqualTo(mine);
                assertThat(progress.doneCount()).isEqualTo(3);
            });
        }
        as(downstreamAdmin(other), () -> {
            OnboardingProgress progress = fx.onboarding.mine();
            assertThat(progress.enterpriseId()).isEqualTo(other);
            assertThat(progress.doneCount()).isZero();
        });
    }

    @Test
    void 平台和上游的人不能用企业自己的入口看_没登录报未登录() {
        as(operator(501), () -> assertError(() -> fx.onboarding.mine(), CommonErrorCode.FORBIDDEN));
        as(upstreamAdmin(9_550_951L), () -> assertError(() -> fx.onboarding.mine(), CommonErrorCode.FORBIDDEN));
        assertError(() -> fx.onboarding.mine(), CommonErrorCode.UNAUTHENTICATED);
    }
}
