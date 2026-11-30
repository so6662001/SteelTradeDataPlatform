package com.sdp.enterprise.admission;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.platform;
import static com.sdp.enterprise.admission.AdmissionFixture.NS_ACCEPTED;
import static com.sdp.enterprise.admission.AdmissionFixture.NS_REFUSED;
import static com.sdp.enterprise.admission.AdmissionFixture.NS_REFUSED_2;
import static com.sdp.enterprise.admission.AdmissionFixture.STEEL;
import static com.sdp.enterprise.admission.AdmissionFixture.STEEL_2;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Role;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseProfile;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.EnterpriseTestKit;
import com.sdp.enterprise.status.DownstreamStatus;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.certification.CertificationStatus;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
 * 运营的准入审核在真的 TiDB 上：四种结论、放回待审核（SM-03 里运营触发的五条转换）和各自不允许的情况；
 * 通过时申请、入驻步骤、板块状态同成同败；并发只有一个成功；通知登记意向的企业；权限、通知、留痕。
 * 表是照迁移脚本建的临时表（it_adm_rev_ 开头），读写用业务后台服务的真实账号。
 */
@SdpIntegrationTest
class AdmissionReviewServiceIT {

    private static final AuditActor SYSTEM = AuditActor.system("it-admission");

    private static AdmissionItDb db;

    private AdmissionFixture fx;

    @BeforeAll
    static void createTables() {
        db = AdmissionItDb.create("it_adm_rev_");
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

    /** 一份条件都齐了、可以通过的待审核申请。 */
    private long readyToApprove(long enterpriseId, String... codes) {
        long applicationId = fx.submit(enterpriseId, codes).application().applicationId();
        fx.confirmAgreement(enterpriseId);
        return applicationId;
    }

    // ------------------------------------------------------------ 通过

    @Test
    void 通过_申请已通过_企业进入板块入驻中_建档带来源_企业认证一步完成_三样同时成() {
        long enterpriseId = fx.newCertified();
        fx.sources.set(id -> Optional.of(EnterpriseSource.MILL_REFERRAL));
        long applicationId = readyToApprove(enterpriseId, STEEL, NS_ACCEPTED);
        fx.clock.advance(Duration.ofHours(1));

        AdmissionDetail detail = fx.review(applicationId, AdmissionConclusion.APPROVE);

        AdmissionApplication approved = fx.application(applicationId);
        assertThat(detail.application()).isEqualTo(approved);
        assertThat(approved.status()).isEqualTo(AdmissionStatus.APPROVED);
        assertThat(approved.statusVersion()).isEqualTo(2);
        assertThat(approved.conclusion()).isEqualTo(AdmissionConclusion.APPROVE);
        assertThat(approved.reviewedBy()).isEqualTo(501L);
        assertThat(approved.reviewedAt()).isEqualTo(fx.now());
        assertThat(detail.allowedConclusions()).as("已通过以后不能再下结论").isEmpty();

        DownstreamStatus status = fx.statuses.find(enterpriseId).orElseThrow();
        assertThat(status.status()).isEqualTo(SectorStatus.ONBOARDING);
        EnterpriseProfile profile = fx.profiles.require(enterpriseId);
        assertThat(profile.downstream()).isTrue();
        assertThat(profile.source()).isEqualTo(EnterpriseSource.MILL_REFERRAL);

        OnboardingStepState step = fx.step(enterpriseId, OnboardingStep.CERTIFICATION);
        assertThat(step.status()).isEqualTo(OnboardingStepStatus.DONE);
        assertThat(step.completedAt()).isEqualTo(fx.now());
        assertThat(step.startedAt()).isEqualTo(fx.now().minusHours(1));
    }

    @Test
    void 通过_通知企业管理员审核结果通过_留痕填被操作企业_板块状态那一条也有() {
        long enterpriseId = fx.newCertified();
        long applicationId = readyToApprove(enterpriseId, STEEL);
        fx.notifications.clear();

        as(operator(501), () -> fx.reviews.review(applicationId, AdmissionConclusion.APPROVE, null, "材料齐全"));

        List<NotificationRequest> results = fx.notifications.of(NotifyEvent.DN_ADMISSION_REVIEW_RESULT);
        assertThat(results).hasSize(1);
        assertThat(results.get(0).enterpriseId()).isEqualTo(enterpriseId);
        assertThat(results.get(0).variables()).containsEntry("item", "准入").containsEntry("result", "通过");
        assertThat(fx.notifications.published()).hasSize(1);

        List<InMemoryAuditLogger.Row> rows = fx.audit.of(AuditAction.ADMISSION_REVIEW);
        assertThat(rows).hasSize(2).allSatisfy(row -> {
            assertThat(row.event().targetEnterpriseId()).isEqualTo(enterpriseId);
            assertThat(row.event().objectId()).isEqualTo(Long.toString(applicationId));
            assertThat(row.event().summary()).isEqualTo("下游准入审核：通过");
            assertThat(row.event().reason()).isEqualTo("材料齐全");
            assertThat(row.actor().userId()).isEqualTo(501L);
        });
        assertThat(rows.get(1).outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(fx.audit.of(AuditAction.ENTERPRISE_STATUS_CHANGE)).hasSize(2)
                .allSatisfy(row -> assertThat(row.event().targetEnterpriseId()).isEqualTo(enterpriseId));
        assertThat(fx.application(applicationId).reviewNote()).isEqualTo("材料齐全");
    }

    @Test
    void 只经营非钢材的经销商_大类在受理范围内_一样能通过() {
        long enterpriseId = fx.newCertified();
        long applicationId = readyToApprove(enterpriseId, NS_ACCEPTED, NS_REFUSED);

        AdmissionDetail detail = fx.review(applicationId, AdmissionConclusion.APPROVE);

        assertThat(detail.application().status()).isEqualTo(AdmissionStatus.APPROVED);
        assertThat(detail.application().nonSteelOnly()).isTrue();
        assertThat(fx.statuses.find(enterpriseId).orElseThrow().status()).isEqualTo(SectorStatus.ONBOARDING);
    }

    @Test
    void 通过的四个条件缺一个都不行_各有错误码_申请不动() {
        // 没确认协议
        long noAgreement = fx.newCertified();
        long noAgreementId = fx.submit(noAgreement, STEEL).application().applicationId();
        assertError(() -> fx.review(noAgreementId, AdmissionConclusion.APPROVE),
                AdmissionErrorCode.ADMISSION_AGREEMENT_NOT_CONFIRMED);

        // 企业认证没通过
        long notCertified = 9_550_903L;
        fx.certification.put(notCertified, "审核中的企业", EnterpriseTestKit.creditCode(notCertified),
                CertificationStatus.IN_REVIEW);
        long notCertifiedId = readyToApprove(notCertified, STEEL);
        assertError(() -> fx.review(notCertifiedId, AdmissionConclusion.APPROVE),
                PortErrorCode.ENTERPRISE_NOT_CERTIFIED);

        // 大类全部不在受理范围内
        long refused = fx.newCertified();
        long refusedId = readyToApprove(refused, NS_REFUSED, NS_REFUSED_2);
        assertError(() -> fx.review(refusedId, AdmissionConclusion.APPROVE),
                AdmissionErrorCode.ADMISSION_NO_ACCEPTED_CATEGORY);

        // 企业类型没纳入
        long processor = fx.newCertified();
        long processorId = fx.submit(processor, BusinessForm.PROCESSOR, STEEL).application().applicationId();
        fx.confirmAgreement(processor);
        assertError(() -> fx.review(processorId, AdmissionConclusion.APPROVE),
                AdmissionErrorCode.ADMISSION_FORM_NOT_ADMITTED);

        for (long applicationId : List.of(noAgreementId, notCertifiedId, refusedId, processorId)) {
            assertThat(fx.application(applicationId).status()).isEqualTo(AdmissionStatus.PENDING);
            assertThat(fx.application(applicationId).statusVersion()).isEqualTo(1);
        }
        assertThat(fx.audit.of(AuditAction.ADMISSION_REVIEW)).as("规则挡下的不留痕").isEmpty();
        assertThat(fx.notifications.of(NotifyEvent.DN_ADMISSION_REVIEW_RESULT)).isEmpty();
    }

    @Test
    void 认证服务没有接入时不能通过_报5660() {
        long enterpriseId = fx.newCertified();
        long applicationId = readyToApprove(enterpriseId, STEEL);
        fx.port.set(Optional.empty());

        assertError(() -> fx.review(applicationId, AdmissionConclusion.APPROVE),
                EnterpriseErrorCode.CERTIFICATION_NOT_CONNECTED);
        as(operator(501), () -> {
            AdmissionDetail detail = fx.reviews.detail(applicationId);
            assertThat(detail.certificationStatus()).as("认证情况不明").isNull();
            assertThat(detail.approveBlockers()).containsExactly(ApproveBlocker.NOT_CERTIFIED);
            assertThat(detail.allowedConclusions()).containsExactly(AdmissionConclusion.RETURN);
        });
        assertThat(fx.application(applicationId).status()).isEqualTo(AdmissionStatus.PENDING);
    }

    @Test
    void 通过时板块状态那一步不成_申请回到原样_入驻步骤不完成_通知不发_留痕记失败() {
        long enterpriseId = fx.newCertified();
        long applicationId = readyToApprove(enterpriseId, STEEL);
        // 这家企业已经在板块里了（不是已退出），板块状态的准入入口会拒绝
        as(operator(502), () -> fx.sectorStatus.admit(enterpriseId, EnterpriseSource.SELF_REGISTERED));
        fx.notifications.clear();
        fx.audit.clear();

        assertError(() -> fx.review(applicationId, AdmissionConclusion.APPROVE),
                EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);

        AdmissionApplication unchanged = fx.application(applicationId);
        assertThat(unchanged.status()).isEqualTo(AdmissionStatus.PENDING);
        assertThat(unchanged.statusVersion()).isEqualTo(1);
        assertThat(unchanged.conclusion()).isNull();
        assertThat(unchanged.reviewedAt()).isNull();
        assertThat(fx.step(enterpriseId, OnboardingStep.CERTIFICATION).status())
                .isEqualTo(OnboardingStepStatus.DOING);
        assertThat(fx.notifications.published()).isEmpty();
        List<InMemoryAuditLogger.Row> rows = fx.audit.of(AuditAction.ADMISSION_REVIEW);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(1).outcome()).isEqualTo(AuditOutcome.FAILURE);
        assertThat(rows.get(1).errorCode()).isEqualTo(EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED.code());
    }

    @Test
    void 申请没更新成_板块状态不动_用过期的状态去更新第二次更新不到() {
        long enterpriseId = fx.newCertified();
        long applicationId = readyToApprove(enterpriseId, STEEL);
        AdmissionApplication stale = fx.application(applicationId);

        assertThat(fx.admissions.review(stale, AdmissionStatus.RETURNED, AdmissionConclusion.RETURN,
                Set.of(SupplementItem.OTHER), null, 501L, fx.now())).isTrue();
        assertThat(fx.admissions.review(stale, AdmissionStatus.APPROVED, AdmissionConclusion.APPROVE, Set.of(), null,
                502L, fx.now())).as("库里的状态和版本号已经不是读到的那个了").isFalse();
        assertThat(fx.admissions.changeStatus(stale, AdmissionStatus.PENDING, fx.now())).isFalse();
        assertThat(fx.admissions.markScopeNoticed(stale, fx.now())).isFalse();
        assertThat(fx.admissions.resubmit(stale, stale, fx.now())).isFalse();

        assertThat(fx.application(applicationId).status()).isEqualTo(AdmissionStatus.RETURNED);
        assertThat(fx.statuses.find(enterpriseId)).isEmpty();
    }

    @Test
    void 几个运营同时通过同一份申请_只有一个成功_企业只进一次板块() throws Exception {
        long enterpriseId = fx.newCertified();
        long applicationId = readyToApprove(enterpriseId, STEEL);
        fx.notifications.clear();
        int threads = 4;
        CyclicBarrier barrier = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        int succeeded = 0;
        try {
            List<Future<Object>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                long userId = 600 + i;
                Callable<Object> task = () -> {
                    RequestContext.setCurrentUser(operator(userId));
                    try {
                        barrier.await();
                        return fx.reviews.review(applicationId, AdmissionConclusion.APPROVE, null, null);
                    } catch (BizException e) {
                        return e.errorCode();
                    } finally {
                        RequestContext.clear();
                    }
                };
                results.add(pool.submit(task));
            }
            for (Future<Object> result : results) {
                Object outcome = result.get();
                if (outcome instanceof AdmissionDetail) {
                    succeeded++;
                } else {
                    assertThat(outcome).isIn(AdmissionErrorCode.ADMISSION_STATUS_CONFLICT,
                            AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);
                }
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(succeeded).isEqualTo(1);
        assertThat(fx.application(applicationId).status()).isEqualTo(AdmissionStatus.APPROVED);
        assertThat(fx.application(applicationId).statusVersion()).isEqualTo(2);
        assertThat(fx.statuses.find(enterpriseId).orElseThrow().statusVersion()).isEqualTo(1);
        assertThat(fx.notifications.of(NotifyEvent.DN_ADMISSION_REVIEW_RESULT)).hasSize(1);
    }

    // ------------------------------------------------------------ 退回补充

    @Test
    void 退回补充_记下要补充什么和意见_通知企业要求补充_企业不进板块() {
        long enterpriseId = fx.newCertified();
        long applicationId = fx.submit(enterpriseId, STEEL).application().applicationId();
        fx.notifications.clear();

        as(operator(501), () -> fx.reviews.review(applicationId, AdmissionConclusion.RETURN,
                List.of(SupplementItem.AGREEMENT, SupplementItem.CERTIFICATION, SupplementItem.AGREEMENT),
                "  请先签署协议  "));

        AdmissionApplication returned = fx.application(applicationId);
        assertThat(returned.status()).isEqualTo(AdmissionStatus.RETURNED);
        assertThat(returned.conclusion()).isEqualTo(AdmissionConclusion.RETURN);
        assertThat(returned.supplementItems()).containsExactly(SupplementItem.CERTIFICATION,
                SupplementItem.AGREEMENT);
        assertThat(returned.reviewNote()).isEqualTo("请先签署协议");
        assertThat(fx.statuses.find(enterpriseId)).isEmpty();
        assertThat(fx.notifications.of(NotifyEvent.DN_ADMISSION_REVIEW_RESULT).get(0).variables())
                .containsEntry("result", "要求补充");
        assertThat(fx.captured.last().before()).containsEntry("申请状态", "PENDING");
        assertThat(fx.captured.last().after()).containsEntry("申请状态", "RETURNED")
                .containsEntry("最近一次审核结论", "RETURN");
    }

    @Test
    void 退回补充没列出补充什么的不行_意见太长的不行() {
        long enterpriseId = fx.newCertified();
        long applicationId = fx.submit(enterpriseId, STEEL).application().applicationId();

        assertError(() -> fx.review(applicationId, AdmissionConclusion.RETURN),
                AdmissionErrorCode.ADMISSION_SUPPLEMENT_REQUIRED);
        as(operator(501), () -> {
            assertError(() -> fx.reviews.review(applicationId, AdmissionConclusion.RETURN, null, null),
                    AdmissionErrorCode.ADMISSION_SUPPLEMENT_REQUIRED);
            assertError(() -> fx.reviews.review(applicationId, AdmissionConclusion.RETURN,
                    List.of(SupplementItem.OTHER), "长".repeat(501)), CommonErrorCode.INVALID_FIELD_FORMAT);
        });
        assertThat(fx.application(applicationId).status()).isEqualTo(AdmissionStatus.PENDING);
    }

    // ------------------------------------------------------------ 登记意向

    @Test
    void 登记意向_只用于大类全部不在受理范围内的_通知企业登记意向() {
        long enterpriseId = fx.newCertified();
        long applicationId = fx.submit(enterpriseId, NS_REFUSED, NS_REFUSED_2).application().applicationId();
        fx.notifications.clear();

        as(operator(501), () -> {
            AdmissionDetail before = fx.reviews.detail(applicationId);
            assertThat(before.allowedConclusions()).containsExactly(AdmissionConclusion.REGISTER_INTENT,
                    AdmissionConclusion.RETURN);
        });
        AdmissionDetail detail = fx.review(applicationId, AdmissionConclusion.REGISTER_INTENT);

        assertThat(detail.application().status()).isEqualTo(AdmissionStatus.INTENT);
        assertThat(fx.statuses.find(enterpriseId)).isEmpty();
        assertThat(fx.notifications.of(NotifyEvent.DN_ADMISSION_REVIEW_RESULT).get(0).variables())
                .containsEntry("result", "登记意向");
    }

    @Test
    void 有大类在受理范围内的不能登记意向() {
        long enterpriseId = fx.newCertified();
        long applicationId = fx.submit(enterpriseId, NS_REFUSED, STEEL).application().applicationId();

        assertError(() -> fx.review(applicationId, AdmissionConclusion.REGISTER_INTENT),
                AdmissionErrorCode.ADMISSION_INTENT_NOT_APPLICABLE);
        assertThat(fx.application(applicationId).status()).isEqualTo(AdmissionStatus.PENDING);
    }

    // ------------------------------------------------------------ 暂缓和放回待审核

    @Test
    void 暂缓_只用于企业类型没纳入的_通知企业暂缓() {
        long enterpriseId = fx.newCertified();
        long applicationId = fx.submit(enterpriseId, BusinessForm.END_USER, STEEL).application().applicationId();
        fx.notifications.clear();

        AdmissionDetail detail = fx.review(applicationId, AdmissionConclusion.DEFER);

        assertThat(detail.application().status()).isEqualTo(AdmissionStatus.DEFERRED);
        assertThat(fx.notifications.of(NotifyEvent.DN_ADMISSION_REVIEW_RESULT).get(0).variables())
                .containsEntry("result", "暂缓");
        assertThat(fx.statuses.find(enterpriseId)).isEmpty();
    }

    @Test
    void 贸易企业不能暂缓_大类全部不受理的加工企业走登记意向不走暂缓() {
        long trader = fx.newCertified();
        long traderId = fx.submit(trader, STEEL).application().applicationId();
        assertError(() -> fx.review(traderId, AdmissionConclusion.DEFER),
                AdmissionErrorCode.ADMISSION_DEFER_NOT_APPLICABLE);

        long processor = fx.newCertified();
        long processorId = fx.submit(processor, BusinessForm.PROCESSOR, NS_REFUSED).application().applicationId();
        assertError(() -> fx.review(processorId, AdmissionConclusion.DEFER),
                AdmissionErrorCode.ADMISSION_DEFER_NOT_APPLICABLE);
        assertThat(fx.review(processorId, AdmissionConclusion.REGISTER_INTENT).application().status())
                .isEqualTo(AdmissionStatus.INTENT);
    }

    @Test
    void 放回待审核_业务方还没纳入这类企业时不行_纳入以后可以_要写依据_通知运营() {
        long enterpriseId = fx.newCertified();
        long applicationId = fx.submit(enterpriseId, BusinessForm.PROCESSOR, STEEL).application().applicationId();
        fx.confirmAgreement(enterpriseId);
        fx.review(applicationId, AdmissionConclusion.DEFER);
        fx.notifications.clear();

        as(operator(501), () -> {
            assertError(() -> fx.reviews.reopen(applicationId, "  "), AdmissionErrorCode.ADMISSION_REASON_REQUIRED);
            assertError(() -> fx.reviews.reopen(applicationId, "业务方来函"),
                    AdmissionErrorCode.ADMISSION_FORM_NOT_ADMITTED);
        });
        assertThat(fx.application(applicationId).status()).isEqualTo(AdmissionStatus.DEFERRED);

        AdmissionReviewService widened = fx.reviews(new AdmissionPolicy(Set.of(BusinessForm.TRADER,
                BusinessForm.PROCESSOR)));
        as(operator(501), () -> {
            AdmissionDetail detail = widened.reopen(applicationId, "业务方来函，加工企业纳入接入范围");
            assertThat(detail.application().status()).isEqualTo(AdmissionStatus.PENDING);
            assertThat(detail.application().statusVersion()).isEqualTo(3);
            assertThat(detail.allowedConclusions()).containsExactly(AdmissionConclusion.APPROVE,
                    AdmissionConclusion.RETURN);
        });
        assertThat(fx.notifications.of(NotifyEvent.OP_PENDING_REVIEW)).hasSize(1);
        InMemoryAuditLogger.Row row = fx.audit.of(AuditAction.ADMISSION_REVIEW).get(3);
        assertThat(row.outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(row.event().summary()).isEqualTo("下游准入审核：暂缓的申请放回待审核");
        assertThat(row.event().reason()).isEqualTo("业务方来函，加工企业纳入接入范围");
        assertThat(row.event().targetEnterpriseId()).isEqualTo(enterpriseId);

        // 放回以后照常审：现在可以通过了
        as(operator(501), () -> assertThat(widened.review(applicationId, AdmissionConclusion.APPROVE, null, null)
                .application().status()).isEqualTo(AdmissionStatus.APPROVED));
    }

    // ------------------------------------------------------------ 不在待审核的申请

    @Test
    void 不在待审核的申请四种结论都不能下_不是暂缓的不能放回() {
        long returned = fx.newCertified();
        long returnedId = fx.submit(returned, STEEL).application().applicationId();
        fx.review(returnedId, AdmissionConclusion.RETURN, SupplementItem.OTHER);
        long intent = fx.newCertified();
        long intentId = fx.submit(intent, NS_REFUSED).application().applicationId();
        fx.review(intentId, AdmissionConclusion.REGISTER_INTENT);
        long deferred = fx.newCertified();
        long deferredId = fx.submit(deferred, BusinessForm.PROCESSOR, STEEL).application().applicationId();
        fx.review(deferredId, AdmissionConclusion.DEFER);
        long approved = fx.newCertified();
        long approvedId = readyToApprove(approved, STEEL);
        fx.review(approvedId, AdmissionConclusion.APPROVE);

        for (long applicationId : List.of(returnedId, intentId, deferredId, approvedId)) {
            for (AdmissionConclusion conclusion : AdmissionConclusion.values()) {
                assertError(() -> fx.review(applicationId, conclusion, SupplementItem.OTHER),
                        AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);
            }
        }
        for (long applicationId : List.of(returnedId, intentId, approvedId)) {
            as(operator(501), () -> assertError(() -> fx.reviews.reopen(applicationId, "依据"),
                    AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED));
        }
        long pendingId = fx.submit(fx.newCertified(), STEEL).application().applicationId();
        as(operator(501), () -> assertError(() -> fx.reviews.reopen(pendingId, "依据"),
                AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED));
    }

    @Test
    void 没有这份申请报3640() {
        as(operator(501), () -> {
            assertError(() -> fx.reviews.detail(404L), AdmissionErrorCode.ADMISSION_NOT_FOUND);
            assertError(() -> fx.reviews.review(404L, AdmissionConclusion.APPROVE, null, null),
                    AdmissionErrorCode.ADMISSION_NOT_FOUND);
            assertError(() -> fx.reviews.reopen(404L, "依据"), AdmissionErrorCode.ADMISSION_NOT_FOUND);
            assertError(() -> fx.reviews.noticeScopeOpened(404L), AdmissionErrorCode.ADMISSION_NOT_FOUND);
        });
    }

    // ------------------------------------------------------------ 通知登记意向的企业

    @Test
    void 大类纳入受理范围以后_找出登记意向里申报过它的企业逐家通知_别的不通知_状态不变() {
        long cement = intent(NS_REFUSED);
        long cable = intent(NS_REFUSED_2);
        long both = intent(NS_REFUSED_2, NS_REFUSED);
        // 待审核的、已经重新提交的都不在登记意向里，不通知
        fx.submit(fx.newCertified(), NS_REFUSED);
        fx.notifications.clear();
        fx.audit.clear();
        fx.categories.accept(NS_REFUSED);
        fx.clock.advance(Duration.ofDays(2));

        int[] noticed = new int[1];
        as(operator(501), () -> noticed[0] = fx.reviews.noticeScopeOpenedByCategories(List.of(NS_REFUSED)));

        assertThat(noticed[0]).isEqualTo(2);
        List<NotificationRequest> sent = fx.notifications.of(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED);
        assertThat(sent.stream().map(NotificationRequest::enterpriseId).toList())
                .containsExactlyInAnyOrder(cement, both);
        assertThat(sent).allSatisfy(request -> assertThat(request.recipientUserIds())
                .containsExactly(downstreamAdmin(request.enterpriseId()).userId()));
        assertThat(fx.notifications.published()).hasSize(2);

        for (long enterpriseId : List.of(cement, both)) {
            AdmissionApplication application = fx.admissions.findByEnterprise(enterpriseId).orElseThrow();
            assertThat(application.status()).as("等企业自己重新提交").isEqualTo(AdmissionStatus.INTENT);
            assertThat(application.statusVersion()).isEqualTo(2);
            assertThat(application.scopeNoticedAt()).isEqualTo(fx.now());
        }
        assertThat(fx.admissions.findByEnterprise(cable).orElseThrow().scopeNoticedAt()).isNull();
        assertThat(fx.audit.of(AuditAction.ADMISSION_REVIEW).stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS)
                .map(row -> row.event().targetEnterpriseId()).toList()).containsExactlyInAnyOrder(cement, both);

        // 企业收到通知以后重新提交，回到待审核
        assertThat(fx.submit(cement, NS_REFUSED).application().status()).isEqualTo(AdmissionStatus.PENDING);
    }

    @Test
    void 通知的入口_给的大类品类里没有报3643_还不在受理范围内报3650_一个都没给就不通知() {
        intent(NS_REFUSED);
        fx.notifications.clear();

        as(operator(501), () -> {
            assertError(() -> fx.reviews.noticeScopeOpenedByCategories(List.of("NO_SUCH")),
                    AdmissionErrorCode.ADMISSION_CATEGORY_INVALID);
            assertError(() -> fx.reviews.noticeScopeOpenedByCategories(List.of(STEEL, NS_REFUSED)),
                    AdmissionErrorCode.ADMISSION_SCOPE_NOT_OPENED);
            assertThat(fx.reviews.noticeScopeOpenedByCategories(List.of())).isZero();
            assertThat(fx.reviews.noticeScopeOpenedByCategories(null)).isZero();
            assertThat(fx.reviews.noticeScopeOpenedByCategories(List.of(STEEL))).as("没有登记意向的企业申报过它").isZero();
        });
        assertThat(fx.notifications.published()).isEmpty();
    }

    @Test
    void 给品类事件用的内部入口_系统任务和平台人员能调_企业端的人不能_没有操作主体的不能() {
        long enterpriseId = intent(NS_REFUSED);
        fx.categories.accept(NS_REFUSED);
        fx.notifications.clear();

        as(downstreamAdmin(enterpriseId), () -> assertError(
                () -> fx.reviews.onCategoriesAccepted(List.of(NS_REFUSED)), CommonErrorCode.FORBIDDEN));
        assertError(() -> fx.reviews.onCategoriesAccepted(List.of(NS_REFUSED)), CommonErrorCode.UNAUTHENTICATED);
        assertThat(fx.notifications.published()).isEmpty();

        int noticed = AuditActors.callAs(SYSTEM, () -> fx.reviews.onCategoriesAccepted(List.of(NS_REFUSED)));

        assertThat(noticed).isEqualTo(1);
        assertThat(fx.notifications.of(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED)).hasSize(1);
        InMemoryAuditLogger.Row row = fx.audit.of(AuditAction.ADMISSION_REVIEW).stream()
                .filter(r -> r.event().summary().startsWith("通知登记意向的企业")).reduce((a, b) -> b).orElseThrow();
        assertThat(row.actor()).isEqualTo(SYSTEM);
        assertThat(row.event().targetEnterpriseId()).isEqualTo(enterpriseId);
    }

    @Test
    void 单独通知一家_申请要在登记意向_申报的大类要已经有受理的() {
        long enterpriseId = fx.newCertified();
        long applicationId = fx.submit(enterpriseId, NS_REFUSED).application().applicationId();

        as(operator(501), () -> {
            assertError(() -> fx.reviews.noticeScopeOpened(applicationId),
                    AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED);
            fx.reviews.review(applicationId, AdmissionConclusion.REGISTER_INTENT, null, null);
            assertError(() -> fx.reviews.noticeScopeOpened(applicationId),
                    AdmissionErrorCode.ADMISSION_SCOPE_NOT_OPENED);
            fx.categories.accept(NS_REFUSED);
            fx.notifications.clear();
            assertThat(fx.reviews.noticeScopeOpened(applicationId)).isEqualTo(1);
        });
        assertThat(fx.notifications.of(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED)).hasSize(1);
        assertThat(fx.application(applicationId).scopeNoticedAt()).isEqualTo(fx.now());
        assertThat(fx.application(applicationId).status()).isEqualTo(AdmissionStatus.INTENT);
    }

    @Test
    void 登记意向的企业多于一批时_一批一批找_不漏不重() {
        List<Long> enterprises = new ArrayList<>();
        // 直接写库造 450 份登记意向的申请（一批看 200 份，要看三批），其中每三份里有一份申报过水泥
        for (int i = 0; i < 450; i++) {
            long enterpriseId = 9_551_000L + i;
            long applicationId = 80_000L + i;
            fx.admissions.insert(new AdmissionApplication(applicationId, enterpriseId, "登记意向的企业" + i,
                    AdmissionStatus.INTENT, 2, BusinessForm.TRADER, true, null, null, null,
                    EnterpriseSource.SELF_REGISTERED, true, 1, enterpriseId * 10 + 1, "联系人",
                    fx.now().minusDays(3), fx.now().minusDays(3).plusSeconds(i % 7), AdmissionConclusion.REGISTER_INTENT,
                    List.of(), null, 501L, fx.now().minusDays(2), null), fx.now());
            fx.admissions.insertCategories(applicationId, 1, List.of(new DeclaredCategory(
                    i % 3 == 0 ? NS_REFUSED : NS_REFUSED_2, true)), fx.now());
            if (i % 3 == 0) {
                enterprises.add(enterpriseId);
            }
        }
        fx.categories.accept(NS_REFUSED);

        int[] noticed = new int[1];
        as(operator(501), () -> noticed[0] = fx.reviews.noticeScopeOpenedByCategories(List.of(NS_REFUSED)));

        assertThat(noticed[0]).isEqualTo(150);
        assertThat(fx.notifications.of(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED).stream()
                .map(NotificationRequest::enterpriseId).toList()).containsExactlyInAnyOrderElementsOf(enterprises);
    }

    // ------------------------------------------------------------ 列表和详情

    @Test
    void 列表_按状态筛按最近提交时间从新到旧_不筛按申请标识从大到小_翻页不重不漏() {
        List<Long> pending = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            pending.add(fx.submit(fx.newCertified(), STEEL).application().applicationId());
            fx.clock.advance(Duration.ofMinutes(1));
        }
        long returnedId = fx.submit(fx.newCertified(), STEEL).application().applicationId();
        fx.review(returnedId, AdmissionConclusion.RETURN, SupplementItem.OTHER);

        as(operator(501), () -> {
            KeysetPage<AdmissionListItem> first = fx.reviews.page(AdmissionStatus.PENDING, null, 2);
            KeysetPage<AdmissionListItem> second = fx.reviews.page(AdmissionStatus.PENDING, first.nextCursor(), 2);
            KeysetPage<AdmissionListItem> third = fx.reviews.page(AdmissionStatus.PENDING, second.nextCursor(), 2);
            assertThat(ids(first)).containsExactly(pending.get(4), pending.get(3));
            assertThat(ids(second)).containsExactly(pending.get(2), pending.get(1));
            assertThat(ids(third)).containsExactly(pending.get(0));
            assertThat(third.nextCursor()).isNull();

            assertThat(ids(fx.reviews.page(AdmissionStatus.RETURNED, null, 20))).containsExactly(returnedId);
            assertThat(fx.reviews.page(AdmissionStatus.APPROVED, null, 20).items()).isEmpty();

            KeysetPage<AdmissionListItem> all = fx.reviews.page(null, null, 4);
            KeysetPage<AdmissionListItem> rest = fx.reviews.page(null, all.nextCursor(), 4);
            List<Long> seen = new ArrayList<>(ids(all));
            seen.addAll(ids(rest));
            assertThat(seen).hasSize(6).doesNotHaveDuplicates().isSortedAccordingTo((a, b) -> Long.compare(b, a));
            assertThat(rest.nextCursor()).isNull();

            // 游标和筛选条件对不上、一页的大小不对，都拒绝
            assertError(() -> fx.reviews.page(null, first.nextCursor(), 2), CommonErrorCode.INVALID_FIELD_FORMAT);
            assertError(() -> fx.reviews.page(AdmissionStatus.PENDING, "不是游标", 2),
                    CommonErrorCode.INVALID_FIELD_FORMAT);
            assertThatThrownBy(() -> fx.reviews.page(null, null, 0)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> fx.reviews.page(null, null, 101)).isInstanceOf(IllegalArgumentException.class);
        });
    }

    @Test
    void 列表每一行带申报的大类和受理情况_协议确认了没有() {
        long confirmed = fx.newCertified();
        long confirmedId = readyToApprove(confirmed, NS_REFUSED, STEEL);
        long notConfirmed = fx.newCertified();
        long notConfirmedId = fx.submit(notConfirmed, STEEL_2).application().applicationId();

        as(operator(501), () -> {
            List<AdmissionListItem> items = fx.reviews.page(AdmissionStatus.PENDING, null, 20).items();
            AdmissionListItem first = items.stream()
                    .filter(item -> item.application().applicationId() == confirmedId).findFirst().orElseThrow();
            AdmissionListItem second = items.stream()
                    .filter(item -> item.application().applicationId() == notConfirmedId).findFirst().orElseThrow();
            assertThat(first.agreementConfirmed()).isTrue();
            assertThat(second.agreementConfirmed()).isFalse();
            assertThat(first.view().categories().stream()
                    .map(c -> c.categoryCode() + ":" + c.main() + ":" + c.acceptance().accepted()).toList())
                    .containsExactly(NS_REFUSED + ":true:false", STEEL + ":false:true");
            assertThat(second.view().categories()).hasSize(1);
        });
        assertThat(fx.audit.of(AuditAction.DATA_QUERY)).as("看列表不留痕").isEmpty();
    }

    @Test
    void 详情_现在的认证和协议情况_能下哪些结论_协议签署记录_查看留痕() {
        long enterpriseId = fx.newCertified();
        long applicationId = fx.submit(enterpriseId, STEEL).application().applicationId();

        as(operator(501), () -> {
            AdmissionDetail before = fx.reviews.detail(applicationId);
            assertThat(before.certificationStatus()).isEqualTo(CertificationStatus.CERTIFIED);
            assertThat(before.certifiedAt()).isNotNull();
            assertThat(before.agreementConfirmed()).isFalse();
            assertThat(before.approveBlockers()).containsExactly(ApproveBlocker.AGREEMENT_NOT_CONFIRMED);
            assertThat(before.allowedConclusions()).containsExactly(AdmissionConclusion.RETURN);
            assertThat(before.signings()).isEmpty();
        });
        fx.confirmAgreement(enterpriseId);
        as(operator(501), () -> {
            AdmissionDetail after = fx.reviews.detail(applicationId);
            assertThat(after.agreementConfirmed()).isTrue();
            assertThat(after.approveBlockers()).isEmpty();
            assertThat(after.allowedConclusions()).containsExactly(AdmissionConclusion.APPROVE,
                    AdmissionConclusion.RETURN);
            assertThat(after.signings()).hasSize(1);
            assertThat(after.signings().get(0).current()).isTrue();
            assertThat(after.signings().get(0).signing().signerUserId())
                    .isEqualTo(downstreamAdmin(enterpriseId).userId());
        });

        List<InMemoryAuditLogger.Row> views = fx.audit.of(AuditAction.DATA_QUERY);
        assertThat(views).hasSize(2).allSatisfy(row -> {
            assertThat(row.event().targetEnterpriseId()).isEqualTo(enterpriseId);
            assertThat(row.event().objectId()).isEqualTo(Long.toString(applicationId));
            assertThat(row.event().summary()).isEqualTo("查看下游准入申请");
        });
    }

    @Test
    void 运营看一家企业的入驻进度和签署记录_查看留痕_没有申请的企业各步都是未开始() {
        long enterpriseId = fx.newCertified();
        fx.submit(enterpriseId, NS_ACCEPTED);
        fx.confirmAgreement(enterpriseId);

        as(operator(501), () -> {
            OnboardingOverview overview = fx.reviews.onboardingOf(enterpriseId);
            assertThat(overview.progress().admissionStatus()).isEqualTo(AdmissionStatus.PENDING);
            assertThat(overview.progress().nonSteelOnly()).isTrue();
            assertThat(overview.progress().doneCount()).isEqualTo(1);
            assertThat(overview.progress().totalCount()).isEqualTo(8);
            assertThat(overview.signings()).hasSize(1);

            OnboardingOverview none = fx.reviews.onboardingOf(9_550_997L);
            assertThat(none.progress().admissionStatus()).isNull();
            assertThat(none.progress().doneCount()).isZero();
            assertThat(none.signings()).isEmpty();
        });
        assertThat(fx.audit.of(AuditAction.DATA_QUERY)).hasSize(2);
        assertThat(fx.audit.of(AuditAction.DATA_QUERY).get(0).event().targetEnterpriseId()).isEqualTo(enterpriseId);
    }

    // ------------------------------------------------------------ 权限

    @Test
    void 运营和超级管理员能审_主数据管理员和数据质量专员只能看_财务和安全审计员看不了() {
        long enterpriseId = fx.newCertified();
        long applicationId = fx.submit(enterpriseId, STEEL).application().applicationId();

        for (Role role : List.of(Role.OP_MASTER, Role.OP_QUALITY)) {
            as(platform(700, role), () -> {
                assertThat(fx.reviews.page(null, null, 20).items()).hasSize(1);
                assertThat(fx.reviews.detail(applicationId).application().applicationId()).isEqualTo(applicationId);
                assertThat(fx.reviews.onboardingOf(enterpriseId).progress().enterpriseId()).isEqualTo(enterpriseId);
                assertError(() -> fx.reviews.review(applicationId, AdmissionConclusion.RETURN,
                        List.of(SupplementItem.OTHER), null), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.reviews.reopen(applicationId, "依据"), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.reviews.noticeScopeOpened(applicationId), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.reviews.noticeScopeOpenedByCategories(List.of(STEEL)),
                        CommonErrorCode.FORBIDDEN);
            });
        }
        for (Role role : List.of(Role.OP_FINANCE, Role.OP_AUDITOR)) {
            as(platform(701, role), () -> {
                assertError(() -> fx.reviews.page(null, null, 20), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.reviews.detail(applicationId), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.reviews.onboardingOf(enterpriseId), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.reviews.review(applicationId, AdmissionConclusion.RETURN,
                        List.of(SupplementItem.OTHER), null), CommonErrorCode.FORBIDDEN);
            });
        }
        as(platform(702, Role.OP_SUPER), () -> assertThat(fx.reviews.review(applicationId,
                AdmissionConclusion.RETURN, List.of(SupplementItem.OTHER), null).application().status())
                .isEqualTo(AdmissionStatus.RETURNED));
    }

    @Test
    void 企业端的人不能审也看不了运营的列表_没登录的报未登录() {
        long enterpriseId = fx.newCertified();
        long applicationId = fx.submit(enterpriseId, STEEL).application().applicationId();

        as(downstreamAdmin(enterpriseId), () -> {
            assertError(() -> fx.reviews.page(null, null, 20), CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.reviews.detail(applicationId), CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.reviews.review(applicationId, AdmissionConclusion.APPROVE, null, null),
                    CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.reviews.reopen(applicationId, "依据"), CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.reviews.onboardingOf(enterpriseId), CommonErrorCode.FORBIDDEN);
        });
        assertError(() -> fx.reviews.page(null, null, 20), CommonErrorCode.UNAUTHENTICATED);
        assertError(() -> fx.reviews.review(applicationId, AdmissionConclusion.APPROVE, null, null),
                CommonErrorCode.UNAUTHENTICATED);
        assertThat(fx.application(applicationId).status()).isEqualTo(AdmissionStatus.PENDING);
    }

    // ------------------------------------------------------------ 辅助

    /** 造一家登记意向的企业，返回企业标识。 */
    private long intent(String... codes) {
        long enterpriseId = fx.newCertified();
        long applicationId = fx.submit(enterpriseId, codes).application().applicationId();
        fx.review(applicationId, AdmissionConclusion.REGISTER_INTENT);
        return enterpriseId;
    }

    private static List<Long> ids(KeysetPage<AdmissionListItem> page) {
        return page.items().stream().map(item -> item.application().applicationId()).toList();
    }
}
