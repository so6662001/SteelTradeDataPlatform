package com.sdp.enterprise.admission;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.downstream;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static com.sdp.enterprise.admission.AdmissionFixture.NS_ACCEPTED;
import static com.sdp.enterprise.admission.AdmissionFixture.NS_REFUSED;
import static com.sdp.enterprise.admission.AdmissionFixture.NS_REFUSED_2;
import static com.sdp.enterprise.admission.AdmissionFixture.STEEL;
import static com.sdp.enterprise.admission.AdmissionFixture.STEEL_2;
import static com.sdp.enterprise.admission.AdmissionFixture.submission;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Role;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.EnterpriseTestKit;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.certification.CertificationStatus;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 企业自己的准入申请在真的 TiDB 上：提交、重新提交（SM-03 里企业触发的三条转换）、不允许的提交、
 * 权限和数据范围、通知和留痕。表是照迁移脚本建的临时表（it_adm_app_ 开头），读写用业务后台服务的真实账号。
 */
@SdpIntegrationTest
class AdmissionApplicationServiceIT {

    private static AdmissionItDb db;

    private AdmissionFixture fx;

    @BeforeAll
    static void createTables() {
        db = AdmissionItDb.create("it_adm_app_");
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

    // ------------------------------------------------------------ 第一次提交

    @Test
    void 第一次提交_进待审核_申报的大类存下来_企业名称取认证信息_提交人和时间取登录态和服务器() {
        long enterpriseId = fx.newCertified();

        AdmissionView view = fx.submit(enterpriseId, STEEL, NS_ACCEPTED, NS_REFUSED);

        AdmissionApplication saved = fx.admissions.findByEnterprise(enterpriseId).orElseThrow();
        assertThat(view.application()).isEqualTo(saved);
        assertThat(saved.status()).isEqualTo(AdmissionStatus.PENDING);
        assertThat(saved.statusVersion()).isEqualTo(1);
        assertThat(saved.submitSeq()).isEqualTo(1);
        assertThat(saved.enterpriseName()).isEqualTo("测试企业" + enterpriseId);
        assertThat(saved.businessForm()).isEqualTo(BusinessForm.TRADER);
        assertThat(saved.nonSteelOnly()).isFalse();
        assertThat(saved.certifiedAtSubmit()).isTrue();
        assertThat(saved.source()).isEqualTo(EnterpriseSource.SELF_REGISTERED);
        assertThat(saved.submittedBy()).isEqualTo(downstreamAdmin(enterpriseId).userId());
        assertThat(saved.submittedByName()).isEqualTo("下游企业管理员");
        assertThat(saved.submittedAt()).isEqualTo(fx.now());
        assertThat(saved.firstSubmittedAt()).isEqualTo(fx.now());
        assertThat(saved.conclusion()).isNull();
        assertThat(saved.reviewedAt()).isNull();

        assertThat(fx.admissions.categories(saved.applicationId(), 1)).containsExactly(
                new DeclaredCategory(STEEL, true), new DeclaredCategory(NS_ACCEPTED, false),
                new DeclaredCategory(NS_REFUSED, false));
        assertThat(view.categories().stream().map(c -> c.categoryCode() + ":" + c.acceptance().accepted()).toList())
                .containsExactly(STEEL + ":true", NS_ACCEPTED + ":true", NS_REFUSED + ":false");
    }

    @Test
    void 第一次提交_入驻的企业认证一步开始_通知运营有新的准入待审核_留痕() {
        long enterpriseId = fx.newCertified();

        AdmissionView view = fx.submit(enterpriseId, STEEL);

        OnboardingStepState step = fx.step(enterpriseId, OnboardingStep.CERTIFICATION);
        assertThat(step.status()).isEqualTo(OnboardingStepStatus.DOING);
        assertThat(step.startedAt()).isEqualTo(fx.now());

        List<NotificationRequest> published = fx.notifications.published();
        assertThat(published).hasSize(1);
        assertThat(published.get(0).event()).isEqualTo(NotifyEvent.OP_PENDING_REVIEW);
        assertThat(published.get(0).variables()).containsEntry("item", "准入");
        assertThat(published.get(0).dedupKey())
                .isEqualTo("admission-" + view.application().applicationId() + "-pending-1");

        List<InMemoryAuditLogger.Row> rows = fx.audit.of(AuditAction.ADMISSION_SUBMIT);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(1).outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(rows.get(1).actor().enterpriseId()).isEqualTo(enterpriseId);
        assertThat(rows.get(1).event().summary()).isEqualTo("下游准入申请：提交");
        assertThat(fx.captured.last().before()).isEmpty();
        assertThat(fx.captured.last().after()).containsEntry("申请状态", "PENDING").containsEntry("第几次提交", "1")
                .containsEntry("企业类型", "TRADER").containsEntry("只经营非钢材", "否")
                .containsEntry("申报的经营大类", STEEL);
        assertThat(fx.audit.text()).as("企业名称不进留痕").doesNotContain("测试企业");
    }

    @Test
    void 只经营非钢材的经销商走同一条路_申请上记下只经营非钢材() {
        long enterpriseId = fx.newCertified();

        AdmissionView view = fx.submit(enterpriseId, NS_ACCEPTED, NS_REFUSED);

        assertThat(view.application().status()).isEqualTo(AdmissionStatus.PENDING);
        assertThat(view.application().nonSteelOnly()).isTrue();
        assertThat(fx.onboarding.of(enterpriseId).nonSteelOnly()).isTrue();
        assertThat(fx.onboarding.of(enterpriseId).steps().stream()
                .filter(step -> step.step() == OnboardingStep.UPLOAD_SETTINGS)
                .map(step -> step.step().title(true)).toList()).containsExactly("粒度设置");
    }

    @Test
    void 申报的大类全部不在受理范围内的_提交以后也是待审核_登记意向由运营下结论() {
        long enterpriseId = fx.newCertified();

        AdmissionView view = fx.submit(enterpriseId, NS_REFUSED, NS_REFUSED_2);

        assertThat(view.application().status()).isEqualTo(AdmissionStatus.PENDING);
        assertThat(view.categories()).noneMatch(category -> category.acceptance().accepted());
    }

    @Test
    void 企业认证还没通过也能提交_申请上记下提交时没通过() {
        long enterpriseId = 9_550_901L;
        fx.certification.put(enterpriseId, "审核中的企业", EnterpriseTestKit.creditCode(enterpriseId),
                CertificationStatus.IN_REVIEW);

        AdmissionView view = fx.submit(enterpriseId, STEEL);

        assertThat(view.application().status()).isEqualTo(AdmissionStatus.PENDING);
        assertThat(view.application().certifiedAtSubmit()).isFalse();
        assertThat(view.application().enterpriseName()).isEqualTo("审核中的企业");
    }

    @Test
    void 认证服务没有接入报5660_认证服务里查不到这家企业报3281_都不留下申请() {
        long enterpriseId = 9_550_902L;
        assertError(() -> fx.submit(enterpriseId, STEEL), PortErrorCode.ENTERPRISE_NOT_CERTIFIED);

        fx.port.set(Optional.empty());
        assertError(() -> fx.submit(enterpriseId, STEEL), EnterpriseErrorCode.CERTIFICATION_NOT_CONNECTED);

        assertThat(fx.admissions.findByEnterprise(enterpriseId)).isEmpty();
        assertThat(fx.notifications.published()).isEmpty();
        assertThat(fx.audit.of(AuditAction.ADMISSION_SUBMIT)).as("没动手的不留痕").isEmpty();
    }

    @Test
    void 入驻来源_邀请流程说得出的按它说的记_说不出的按自主注册() {
        long invited = fx.newCertified();
        long self = fx.newCertified();
        fx.sources.set(enterpriseId -> enterpriseId == invited ? Optional.of(EnterpriseSource.MILL_REFERRAL)
                : Optional.empty());

        assertThat(fx.submit(invited, STEEL).application().source()).isEqualTo(EnterpriseSource.MILL_REFERRAL);
        assertThat(fx.submit(self, STEEL).application().source()).isEqualTo(EnterpriseSource.SELF_REGISTERED);

        // 提交以后才确认带动关系的：通过以前可以补记，通过以后不改
        assertThat(fx.applications.recordSource(self, EnterpriseSource.AGENT_REFERRAL)).isTrue();
        assertThat(fx.admissions.findByEnterprise(self).orElseThrow().source())
                .isEqualTo(EnterpriseSource.AGENT_REFERRAL);
        assertThat(fx.applications.recordSource(9_550_999L, EnterpriseSource.AGENT_REFERRAL))
                .as("没有申请的企业没处记").isFalse();
    }

    // ------------------------------------------------------------ 申报内容不合规

    @Test
    void 申报内容不合规的各有错误码_都不留下申请也不留痕() {
        long enterpriseId = fx.newCertified();
        as(downstreamAdmin(enterpriseId), () -> {
            assertError(() -> fx.applications.submit(submission(BusinessForm.TRADER)),
                    CommonErrorCode.INVALID_FIELD_FORMAT);
            assertError(() -> fx.applications.submit(submission(BusinessForm.TRADER, STEEL, "NO_SUCH")),
                    AdmissionErrorCode.ADMISSION_CATEGORY_INVALID);
            assertError(() -> fx.applications.submit(new AdmissionSubmission(List.of(
                    new DeclaredCategory(STEEL, true), new DeclaredCategory(STEEL_2, true)), BusinessForm.TRADER,
                    null, null, null)), AdmissionErrorCode.ADMISSION_MAIN_CATEGORY_INVALID);
            assertError(() -> fx.applications.submit(new AdmissionSubmission(List.of(
                    new DeclaredCategory(NS_ACCEPTED, true)), BusinessForm.TRADER, null, "TIER_1", null)),
                    AdmissionErrorCode.ADMISSION_SCALE_TIER_MISMATCH);
            assertError(() -> fx.applications.submit(submission(null, STEEL)),
                    CommonErrorCode.REQUIRED_FIELD_MISSING);
        });
        fx.categories.disable(STEEL_2);
        assertError(() -> fx.submit(enterpriseId, STEEL, STEEL_2), AdmissionErrorCode.ADMISSION_CATEGORY_INVALID);

        assertThat(fx.admissions.findByEnterprise(enterpriseId)).isEmpty();
        assertThat(fx.audit.rows()).isEmpty();
    }

    @Test
    void 所在地和规模档照填的存() {
        long enterpriseId = fx.newCertified();
        as(downstreamAdmin(enterpriseId), () -> fx.applications.submit(new AdmissionSubmission(List.of(
                new DeclaredCategory(STEEL, true), new DeclaredCategory(NS_ACCEPTED, false)), BusinessForm.TRADER,
                "310000", "TIER_3", "NS_TIER_1")));

        AdmissionApplication saved = fx.admissions.findByEnterprise(enterpriseId).orElseThrow();
        assertThat(saved.regionCode()).isEqualTo("310000");
        assertThat(saved.steelScaleTier()).isEqualTo("TIER_3");
        assertThat(saved.nonSteelScaleTier()).isEqualTo("NS_TIER_1");
    }

    // ------------------------------------------------------------ 重新提交和不允许的提交

    @Test
    void 待审核的申请不能再提交() {
        long enterpriseId = fx.newCertified();
        fx.submit(enterpriseId, STEEL);

        assertError(() -> fx.submit(enterpriseId, STEEL, STEEL_2),
                AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);

        AdmissionApplication saved = fx.admissions.findByEnterprise(enterpriseId).orElseThrow();
        assertThat(saved.submitSeq()).isEqualTo(1);
        assertThat(fx.admissions.categories(saved.applicationId(), 2)).isEmpty();
    }

    @Test
    void 退回补充以后重新提交_回到待审核_提交序号加一_新旧两次申报的大类都在_上次的结论留着() {
        long enterpriseId = fx.newCertified();
        long applicationId = fx.submit(enterpriseId, STEEL).application().applicationId();
        fx.review(applicationId, AdmissionConclusion.RETURN, SupplementItem.CATEGORY_NOTE);
        fx.notifications.clear();
        fx.clock.advance(Duration.ofHours(3));

        AdmissionView again = fx.submit(enterpriseId, STEEL_2, NS_ACCEPTED);

        AdmissionApplication saved = again.application();
        assertThat(saved.applicationId()).as("一家企业只有一份申请").isEqualTo(applicationId);
        assertThat(saved.status()).isEqualTo(AdmissionStatus.PENDING);
        assertThat(saved.statusVersion()).isEqualTo(3);
        assertThat(saved.submitSeq()).isEqualTo(2);
        assertThat(saved.submittedAt()).isEqualTo(fx.now());
        assertThat(saved.firstSubmittedAt()).isEqualTo(fx.now().minusHours(3));
        assertThat(saved.conclusion()).isEqualTo(AdmissionConclusion.RETURN);
        assertThat(saved.supplementItems()).containsExactly(SupplementItem.CATEGORY_NOTE);
        assertThat(fx.admissions.categories(applicationId, 1)).containsExactly(new DeclaredCategory(STEEL, true));
        assertThat(fx.admissions.categories(applicationId, 2)).containsExactly(new DeclaredCategory(STEEL_2, true),
                new DeclaredCategory(NS_ACCEPTED, false));
        assertThat(again.categories().stream().map(EvaluatedCategory::categoryCode).toList())
                .containsExactly(STEEL_2, NS_ACCEPTED);

        assertThat(fx.notifications.of(NotifyEvent.OP_PENDING_REVIEW)).hasSize(1);
        assertThat(fx.notifications.of(NotifyEvent.OP_PENDING_REVIEW).get(0).dedupKey())
                .isEqualTo("admission-" + applicationId + "-pending-3");
        assertThat(fx.captured.last().before()).containsEntry("申请状态", "RETURNED");
        assertThat(fx.captured.last().after()).containsEntry("申请状态", "PENDING").containsEntry("第几次提交", "2");
        assertThat(fx.audit.of(AuditAction.ADMISSION_SUBMIT).get(3).event().summary())
                .isEqualTo("下游准入申请：重新提交");
    }

    @Test
    void 登记意向以后_申报的大类还都不受理时不能重新提交_开始受理以后可以() {
        long enterpriseId = fx.newCertified();
        long applicationId = fx.submit(enterpriseId, NS_REFUSED).application().applicationId();
        fx.review(applicationId, AdmissionConclusion.REGISTER_INTENT);

        assertError(() -> fx.submit(enterpriseId, NS_REFUSED, NS_REFUSED_2),
                AdmissionErrorCode.ADMISSION_SCOPE_NOT_OPENED);
        assertThat(fx.application(applicationId).status()).isEqualTo(AdmissionStatus.INTENT);

        fx.categories.accept(NS_REFUSED);
        AdmissionView again = fx.submit(enterpriseId, NS_REFUSED, NS_REFUSED_2);

        assertThat(again.application().status()).isEqualTo(AdmissionStatus.PENDING);
        assertThat(again.application().submitSeq()).isEqualTo(2);
        assertThat(fx.audit.of(AuditAction.ADMISSION_SUBMIT).get(3).event().summary())
                .isEqualTo("下游准入申请：受理范围扩大后通知并重新提交");
    }

    @Test
    void 已通过和暂缓的申请企业不能再提交() {
        long approved = fx.newCertified();
        long approvedId = fx.submit(approved, STEEL).application().applicationId();
        fx.confirmAgreement(approved);
        fx.review(approvedId, AdmissionConclusion.APPROVE);
        assertError(() -> fx.submit(approved, STEEL, STEEL_2), AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);

        long deferred = fx.newCertified();
        long deferredId = fx.submit(deferred, BusinessForm.PROCESSOR, STEEL).application().applicationId();
        fx.review(deferredId, AdmissionConclusion.DEFER);
        assertError(() -> fx.submit(deferred, BusinessForm.TRADER, STEEL),
                AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);

        assertThat(fx.application(approvedId).status()).isEqualTo(AdmissionStatus.APPROVED);
        assertThat(fx.application(deferredId).status()).isEqualTo(AdmissionStatus.DEFERRED);
        assertThat(fx.application(deferredId).businessForm()).isEqualTo(BusinessForm.PROCESSOR);
    }

    @Test
    void 同一家企业同时提交两次_只有一次成功_只有一份申请() throws Exception {
        long enterpriseId = fx.newCertified();
        int threads = 4;
        CyclicBarrier barrier = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Object>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<Object> task = () -> {
                    RequestContext.setCurrentUser(downstreamAdmin(enterpriseId));
                    try {
                        barrier.await();
                        return fx.applications.submit(submission(BusinessForm.TRADER, STEEL));
                    } catch (BizException e) {
                        return e.errorCode();
                    } finally {
                        RequestContext.clear();
                    }
                };
                results.add(pool.submit(task));
            }
            int succeeded = 0;
            for (Future<Object> result : results) {
                Object outcome = result.get();
                if (outcome instanceof AdmissionView) {
                    succeeded++;
                } else {
                    assertThat(outcome).isIn(AdmissionErrorCode.ADMISSION_STATUS_CONFLICT,
                            AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);
                }
            }
            assertThat(succeeded).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        AdmissionApplication saved = fx.admissions.findByEnterprise(enterpriseId).orElseThrow();
        assertThat(saved.submitSeq()).isEqualTo(1);
        assertThat(fx.admissions.categories(saved.applicationId(), 1)).hasSize(1);
        assertThat(fx.notifications.of(NotifyEvent.OP_PENDING_REVIEW)).as("没成的那几次不发通知").hasSize(1);
    }

    // ------------------------------------------------------------ 权限和数据范围

    @Test
    void 只有企业管理员能提交_数据管理员只能看_对接员和只读成员看不了() {
        long enterpriseId = fx.newCertified();
        fx.submit(enterpriseId, STEEL);

        as(downstream(enterpriseId, Role.DN_DATA), () -> {
            assertThat(fx.applications.mine()).isPresent();
            assertThat(fx.applications.categoryOptions()).hasSize(14);
            assertError(() -> fx.applications.submit(submission(BusinessForm.TRADER, STEEL)),
                    CommonErrorCode.FORBIDDEN);
        });
        for (Role role : List.of(Role.DN_INTEGRATOR, Role.DN_READONLY)) {
            as(downstream(enterpriseId, role), () -> {
                assertError(() -> fx.applications.mine(), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.applications.categoryOptions(), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.applications.submit(submission(BusinessForm.TRADER, STEEL)),
                        CommonErrorCode.FORBIDDEN);
            });
        }
    }

    @Test
    void 运营和上游的人不能替企业提交_没登录的报未登录() {
        as(operator(501), () -> assertError(() -> fx.applications.submit(submission(BusinessForm.TRADER, STEEL)),
                CommonErrorCode.FORBIDDEN));
        as(upstreamAdmin(9_550_950L), () -> {
            assertError(() -> fx.applications.submit(submission(BusinessForm.TRADER, STEEL)),
                    CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.applications.mine(), CommonErrorCode.FORBIDDEN);
        });
        assertError(() -> fx.applications.submit(submission(BusinessForm.TRADER, STEEL)),
                CommonErrorCode.UNAUTHENTICATED);
        assertError(() -> fx.applications.mine(), CommonErrorCode.UNAUTHENTICATED);
    }

    @Test
    void 企业只看得到自己的申请_企业标识取登录态() {
        long mine = fx.newCertified();
        long other = fx.newCertified();
        fx.submit(mine, STEEL);
        fx.submit(other, NS_ACCEPTED);

        as(downstreamAdmin(mine), () -> {
            AdmissionView view = fx.applications.mine().orElseThrow();
            assertThat(view.application().enterpriseId()).isEqualTo(mine);
            assertThat(view.categories().stream().map(EvaluatedCategory::categoryCode).toList())
                    .containsExactly(STEEL);
        });
        as(downstreamAdmin(9_550_998L), () -> assertThat(fx.applications.mine()).as("没提交过").isEmpty());
    }

    @Test
    void 看申请时大类在不在受理范围内是现问的_受理范围变了跟着变() {
        long enterpriseId = fx.newCertified();
        fx.submit(enterpriseId, NS_REFUSED);

        as(downstreamAdmin(enterpriseId), () -> assertThat(fx.applications.mine().orElseThrow().categories().get(0)
                .acceptance().accepted()).isFalse());
        fx.categories.accept(NS_REFUSED);
        as(downstreamAdmin(enterpriseId), () -> assertThat(fx.applications.mine().orElseThrow().categories().get(0)
                .acceptance().accepted()).isTrue());
    }
}
