package com.sdp.enterprise.admission;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.downstream;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.admission.AdmissionFixture.VERSION_1;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Role;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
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
 * 协议在线确认在真的 TiDB 上：记下版本、确认人、时间；只有企业管理员能确认；版本不对、没勾选的不行；
 * 重复确认只有一条记录；协议出了新版本以后要重新确认。表是照迁移脚本建的临时表（it_adm_agr_ 开头）。
 */
@SdpIntegrationTest
class AgreementServiceIT {

    private static final AgreementType TYPE = AgreementType.DATA_AUTHORIZATION;

    private static AdmissionItDb db;

    private AdmissionFixture fx;

    @BeforeAll
    static void createTables() {
        db = AdmissionItDb.create("it_adm_agr_");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        fx = new AdmissionFixture(db);
        fx.publishAgreement(VERSION_1, fx.now().minusDays(1));
    }

    @Test
    void 确认_记下协议版本_确认人_时间_人和企业取登录态_时间取服务器() {
        long enterpriseId = fx.newCertified();
        fx.clock.advance(Duration.ofMinutes(7));

        as(downstreamAdmin(enterpriseId), () -> {
            AgreementStatus before = fx.agreements.mine(TYPE);
            assertThat(before.confirmed()).isFalse();
            assertThat(before.current().version()).isEqualTo(VERSION_1);
            assertThat(before.current().title()).isEqualTo("数据授权协议");

            AgreementStatus status = fx.agreements.confirm(TYPE, VERSION_1, true);

            assertThat(status.confirmed()).isTrue();
            AgreementSigning signing = status.signing();
            assertThat(signing.enterpriseId()).isEqualTo(enterpriseId);
            assertThat(signing.agreementType()).isEqualTo(TYPE);
            assertThat(signing.agreementVersion()).isEqualTo(VERSION_1);
            assertThat(signing.signerUserId()).isEqualTo(downstreamAdmin(enterpriseId).userId());
            assertThat(signing.signerName()).isEqualTo("下游企业管理员");
            assertThat(signing.signedAt()).isEqualTo(fx.now());
            assertThat(fx.agreements.mine(TYPE).signing()).isEqualTo(signing);
        });
        assertThat(fx.agreementStore.findSigning(enterpriseId, TYPE, VERSION_1)).isPresent();
        assertThat(fx.agreements.currentConfirmed(enterpriseId, TYPE)).isTrue();
    }

    @Test
    void 确认_入驻的签署协议一步完成_留痕() {
        long enterpriseId = fx.newCertified();

        fx.confirmAgreement(enterpriseId);

        OnboardingStepState step = fx.step(enterpriseId, OnboardingStep.AGREEMENT);
        assertThat(step.status()).isEqualTo(OnboardingStepStatus.DONE);
        assertThat(step.completedAt()).isEqualTo(fx.now());
        List<InMemoryAuditLogger.Row> rows = fx.audit.of(AuditAction.AGREEMENT_CONFIRM);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(1).outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(rows.get(1).actor().enterpriseId()).isEqualTo(enterpriseId);
        assertThat(rows.get(1).event().objectId()).isEqualTo("DATA_AUTHORIZATION:V1.0");
        assertThat(rows.get(1).event().summary()).isEqualTo("在线确认《数据授权协议》");
        assertThat(fx.captured.last().after()).containsEntry("协议版本", VERSION_1).containsKey("确认时间");
    }

    @Test
    void 没勾选已阅读并同意的不行_版本不是现行的不行_协议还没发布的不行() {
        long enterpriseId = fx.newCertified();

        as(downstreamAdmin(enterpriseId), () -> {
            assertError(() -> fx.agreements.confirm(TYPE, VERSION_1, false),
                    AdmissionErrorCode.AGREEMENT_NOT_ACKNOWLEDGED);
            assertError(() -> fx.agreements.confirm(TYPE, "V0.9", true),
                    AdmissionErrorCode.AGREEMENT_VERSION_OUTDATED);
            assertError(() -> fx.agreements.confirm(TYPE, null, true),
                    AdmissionErrorCode.AGREEMENT_VERSION_OUTDATED);
        });
        assertThat(fx.agreementStore.signingsOf(enterpriseId)).isEmpty();
        assertThat(fx.audit.rows()).isEmpty();

        db.truncate();
        as(downstreamAdmin(enterpriseId), () -> {
            assertError(() -> fx.agreements.mine(TYPE), AdmissionErrorCode.AGREEMENT_NOT_PUBLISHED);
            assertError(() -> fx.agreements.confirm(TYPE, VERSION_1, true),
                    AdmissionErrorCode.AGREEMENT_NOT_PUBLISHED);
        });
        assertThat(fx.agreements.currentConfirmed(enterpriseId, TYPE)).isFalse();
    }

    @Test
    void 还没到生效时间的版本不算现行() {
        long enterpriseId = fx.newCertified();
        fx.publishAgreement("V2.0", fx.now().plusDays(3));

        as(downstreamAdmin(enterpriseId), () -> {
            assertThat(fx.agreements.mine(TYPE).current().version()).isEqualTo(VERSION_1);
            assertError(() -> fx.agreements.confirm(TYPE, "V2.0", true),
                    AdmissionErrorCode.AGREEMENT_VERSION_OUTDATED);
        });
    }

    @Test
    void 只有企业管理员能看能确认_别的角色和别的端的人都不行_没登录报未登录() {
        long enterpriseId = fx.newCertified();

        for (Role role : List.of(Role.DN_DATA, Role.DN_INTEGRATOR, Role.DN_READONLY)) {
            as(downstream(enterpriseId, role), () -> {
                assertError(() -> fx.agreements.mine(TYPE), CommonErrorCode.FORBIDDEN);
                assertError(() -> fx.agreements.confirm(TYPE, VERSION_1, true), CommonErrorCode.FORBIDDEN);
            });
        }
        as(operator(501), () -> {
            assertError(() -> fx.agreements.mine(TYPE), CommonErrorCode.FORBIDDEN);
            assertError(() -> fx.agreements.confirm(TYPE, VERSION_1, true), CommonErrorCode.FORBIDDEN);
        });
        assertError(() -> fx.agreements.mine(TYPE), CommonErrorCode.UNAUTHENTICATED);
        assertError(() -> fx.agreements.confirm(TYPE, VERSION_1, true), CommonErrorCode.UNAUTHENTICATED);
        assertThat(fx.agreementStore.signingsOf(enterpriseId)).isEmpty();
    }

    @Test
    void 重复确认_还是原来那条记录_确认人和时间不改_不再留痕() {
        long enterpriseId = fx.newCertified();
        fx.confirmAgreement(enterpriseId);
        AgreementSigning first = fx.agreementStore.findSigning(enterpriseId, TYPE, VERSION_1).orElseThrow();
        fx.clock.advance(Duration.ofDays(1));

        as(downstreamAdmin(enterpriseId), () -> assertThat(fx.agreements.confirm(TYPE, VERSION_1, true).signing())
                .isEqualTo(first));

        assertThat(fx.agreementStore.signingsOf(enterpriseId)).containsExactly(first);
        assertThat(fx.audit.of(AuditAction.AGREEMENT_CONFIRM)).hasSize(2);
        assertThat(fx.step(enterpriseId, OnboardingStep.AGREEMENT).completedAt()).isEqualTo(first.signedAt());
    }

    @Test
    void 同时确认几次_只有一条签署记录_每个请求拿到的都是它() throws Exception {
        long enterpriseId = fx.newCertified();
        int threads = 4;
        CyclicBarrier barrier = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        Set<Long> signingIds = new HashSet<>();
        try {
            List<Future<AgreementStatus>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<AgreementStatus> task = () -> {
                    RequestContext.setCurrentUser(downstreamAdmin(enterpriseId));
                    try {
                        barrier.await();
                        return fx.agreements.confirm(TYPE, VERSION_1, true);
                    } finally {
                        RequestContext.clear();
                    }
                };
                results.add(pool.submit(task));
            }
            for (Future<AgreementStatus> result : results) {
                signingIds.add(result.get().signing().signingId());
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(fx.agreementStore.signingsOf(enterpriseId)).hasSize(1);
        assertThat(signingIds).containsExactly(fx.agreementStore.signingsOf(enterpriseId).get(0).signingId());
    }

    @Test
    void 协议出了新版本_对新版本是没确认_旧的签署记录还在但不是现行的_确认新版本以后两条都在() {
        long enterpriseId = fx.newCertified();
        fx.confirmAgreement(enterpriseId);
        fx.clock.advance(Duration.ofDays(10));
        fx.publishAgreement("V2.0", fx.now().minusHours(1));

        assertThat(fx.agreements.currentConfirmed(enterpriseId, TYPE)).isFalse();
        assertThat(fx.agreements.signingsOf(enterpriseId)).hasSize(1)
                .allSatisfy(view -> assertThat(view.current()).isFalse());
        as(downstreamAdmin(enterpriseId), () -> {
            AgreementStatus status = fx.agreements.mine(TYPE);
            assertThat(status.current().version()).isEqualTo("V2.0");
            assertThat(status.confirmed()).isFalse();
            assertError(() -> fx.agreements.confirm(TYPE, VERSION_1, true),
                    AdmissionErrorCode.AGREEMENT_VERSION_OUTDATED);
            assertThat(fx.agreements.confirm(TYPE, "V2.0", true).confirmed()).isTrue();
        });

        List<SigningView> signings = fx.agreements.signingsOf(enterpriseId);
        assertThat(signings.stream().map(view -> view.signing().agreementVersion() + ":" + view.current()).toList())
                .containsExactly("V2.0:true", "V1.0:false");
        assertThat(fx.agreements.currentConfirmed(enterpriseId, TYPE)).isTrue();
    }

    @Test
    void 企业只确认得了自己的_别的企业不受影响_一批企业里谁确认了() {
        long confirmed = fx.newCertified();
        long other = fx.newCertified();
        fx.confirmAgreement(confirmed);

        assertThat(fx.agreements.currentConfirmed(other, TYPE)).isFalse();
        as(downstreamAdmin(other), () -> assertThat(fx.agreements.mine(TYPE).confirmed()).isFalse());
        assertThat(fx.agreements.currentConfirmedAmong(List.of(confirmed, other, 9_550_996L), TYPE))
                .containsExactly(confirmed);
        assertThat(fx.agreements.currentConfirmedAmong(List.of(), TYPE)).isEmpty();
        assertThat(fx.agreements.signingsOf(other)).isEmpty();
    }
}
