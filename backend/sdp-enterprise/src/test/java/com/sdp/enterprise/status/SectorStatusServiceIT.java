package com.sdp.enterprise.status;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.downstream;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.platform;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditOperation;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Role;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseItDb;
import com.sdp.enterprise.EnterpriseProfile;
import com.sdp.enterprise.EnterpriseProfileService;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.EnterpriseTestKit;
import com.sdp.enterprise.EnterpriseTestKit.CapturingAudit;
import com.sdp.enterprise.EnterpriseTestKit.FakeCertification;
import com.sdp.enterprise.EnterpriseTestKit.TestClock;
import com.sdp.enterprise.EnterpriseTestKit.TestIds;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusEventStore;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusStore;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.certification.CertificationStatus;
import com.sdp.ports.certification.EnterpriseCertificationPort;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 板块状态服务在真的 TiDB 上：状态、事件、留痕三样对得上；并发只有一个成功；状态没改成事件不发，状态改了事件不丢。
 * 表是照迁移脚本建的临时表（it_ent_svc_ 开头），读写用业务后台服务的真实账号。
 */
@SdpIntegrationTest
class SectorStatusServiceIT {

    private static final Instant START = Instant.parse("2026-11-29T02:00:00Z");
    private static final AtomicLong NEXT_ENTERPRISE = new AtomicLong(9_530_100L);
    private static final AuditActor SYSTEM = AuditActor.system("it-enterprise");

    private static EnterpriseItDb db;

    private final TestClock clock = new TestClock(START);
    private final FakeCertification certification = new FakeCertification();
    private final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    private final CapturingAudit captured = new CapturingAudit(audit);
    private final List<SectorStatusChangedEvent> delivered = new CopyOnWriteArrayList<>();
    private final List<SectorStatusListener> listeners = new CopyOnWriteArrayList<>();

    private JdbcSectorStatusStore statuses;
    private JdbcSectorStatusEventStore events;
    private SectorStatusEventDispatcher dispatcher;
    private EnterpriseProfileService profiles;
    private SectorStatusService service;

    @BeforeAll
    static void createTables() {
        db = EnterpriseItDb.create("it_ent_svc_");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void setUp() {
        statuses = new JdbcSectorStatusStore(db.app(), db.tables());
        events = new JdbcSectorStatusEventStore(db.app(), db.tables());
        listeners.add(delivered::add);
        service = service(events, Optional.of(certification));
    }

    private SectorStatusService service(SectorStatusEventStore eventStore,
            Optional<EnterpriseCertificationPort> port) {
        return service(eventStore, port, captured);
    }

    private SectorStatusService service(SectorStatusEventStore eventStore,
            Optional<EnterpriseCertificationPort> port, AuditLogger auditLogger) {
        TestIds ids = new TestIds();
        dispatcher = new SectorStatusEventDispatcher(eventStore, () -> listeners, db.appTransaction(),
                Duration.ofSeconds(60));
        profiles = new EnterpriseProfileService(new JdbcEnterpriseStore(db.app(), db.tables()),
                new JdbcBuyerStore(db.app(), db.tables()), ids, auditLogger, db.appTransaction(), () -> port, clock);
        return new SectorStatusService(statuses, eventStore, dispatcher, profiles, ids, auditLogger,
                db.appTransaction(), clock, Duration.ofDays(7));
    }

    // ------------------------------------------------------------ 准入

    @Test
    void 准入通过_建档_状态入驻中_事件发出_留痕填被操作企业() {
        long enterpriseId = newCertified();

        as(operator(501), () -> service.admit(enterpriseId, EnterpriseSource.MILL_REFERRAL));

        EnterpriseProfile profile = profiles.require(enterpriseId);
        assertThat(profile.downstream()).isTrue();
        assertThat(profile.upstream()).isFalse();
        assertThat(profile.name()).isEqualTo("测试企业" + enterpriseId);
        assertThat(profile.creditCode()).isEqualTo(EnterpriseTestKit.creditCode(enterpriseId));
        assertThat(profile.source()).isEqualTo(EnterpriseSource.MILL_REFERRAL);
        assertThat(profile.certifiedAt()).isEqualTo(LocalDateTime.of(2026, 1, 5, 10, 0));
        assertThat(profile.joinedAt()).isEqualTo(now());

        DownstreamStatus status = statuses.find(enterpriseId).orElseThrow();
        assertThat(status).isEqualTo(new DownstreamStatus(enterpriseId, SectorStatus.ONBOARDING, 1, now(), null, null,
                null));
        assertThat(statuses.uploadAccepted(enterpriseId)).isTrue();

        assertThat(delivered).hasSize(1);
        SectorStatusChangedEvent event = delivered.get(0);
        assertThat(event.enterpriseId()).isEqualTo(enterpriseId);
        assertThat(event.transition()).isEqualTo(SectorTransition.ADMIT);
        assertThat(event.fromStatus()).isNull();
        assertThat(event.toStatus()).isEqualTo(SectorStatus.ONBOARDING);
        assertThat(event.statusVersion()).isEqualTo(1);
        assertThat(event.actorType()).isEqualTo(StatusActorType.OPERATOR);
        assertThat(event.occurredAt()).isEqualTo(now());
        assertThat(eventRows(enterpriseId)).singleElement()
                .satisfies(row -> assertThat(row).containsEntry("dispatch_state", 1)
                        .containsEntry("actor_user_id", 501L).containsEntry("event_id", event.eventId()));

        assertThat(audit.of(AuditAction.ENTERPRISE_STATUS_CHANGE)).hasSize(2).allSatisfy(row -> {
            assertThat(row.event().targetEnterpriseId()).isEqualTo(enterpriseId);
            assertThat(row.event().objectType()).isEqualTo("ENTERPRISE_SECTOR_STATUS");
            assertThat(row.event().objectId()).isEqualTo(String.valueOf(enterpriseId));
            assertThat(row.actor().userId()).isEqualTo(501L);
        });
        assertThat(audit.of(AuditAction.ENTERPRISE_STATUS_CHANGE).get(1).outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(audit.text()).as("企业名称和信用代码不进留痕").doesNotContain("测试企业")
                .doesNotContain(EnterpriseTestKit.creditCode(enterpriseId));
    }

    @Test
    void 企业认证没通过不能准入_什么都不写() {
        long enterpriseId = NEXT_ENTERPRISE.incrementAndGet();
        certification.put(enterpriseId, "审核中的企业", EnterpriseTestKit.creditCode(enterpriseId),
                CertificationStatus.IN_REVIEW);
        long unknown = NEXT_ENTERPRISE.incrementAndGet();

        as(operator(501), () -> {
            assertError(() -> service.admit(enterpriseId, null), PortErrorCode.ENTERPRISE_NOT_CERTIFIED);
            assertError(() -> service.admit(unknown, null), PortErrorCode.ENTERPRISE_NOT_CERTIFIED);
        });

        assertThat(profiles.find(enterpriseId)).isEmpty();
        assertThat(statuses.find(enterpriseId)).isEmpty();
        assertThat(statuses.uploadAccepted(enterpriseId)).as("没有板块状态的企业不收数据").isFalse();
        assertThat(eventRows(enterpriseId)).isEmpty();
        assertThat(delivered).isEmpty();
    }

    @Test
    void 企业认证端口没有接_准入报明确的错误() {
        long enterpriseId = newCertified();
        SectorStatusService noPort = service(events, Optional.empty());

        as(operator(501), () -> assertError(() -> noPort.admit(enterpriseId, null),
                EnterpriseErrorCode.CERTIFICATION_NOT_CONNECTED));

        assertThat(statuses.find(enterpriseId)).isEmpty();
    }

    @Test
    void 准入只能由平台人员或系统任务触发() {
        long enterpriseId = newCertified();

        as(downstreamAdmin(enterpriseId), () -> assertError(() -> service.admit(enterpriseId, null),
                CommonErrorCode.FORBIDDEN));
        assertError(() -> service.admit(enterpriseId, null), CommonErrorCode.UNAUTHENTICATED);
        assertThat(statuses.find(enterpriseId)).isEmpty();

        AuditActors.runAs(SYSTEM, () -> service.admit(enterpriseId, null));
        assertThat(delivered).singleElement()
                .satisfies(event -> assertThat(event.actorType()).isEqualTo(StatusActorType.SYSTEM));
        assertThat(eventRows(enterpriseId).get(0).get("actor_user_id")).isNull();
    }

    @Test
    void 已经在板块里的企业不能再准入() {
        long enterpriseId = admitted();

        as(operator(501), () -> assertError(() -> service.admit(enterpriseId, null),
                EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED));

        assertThat(statuses.find(enterpriseId).orElseThrow().statusVersion()).isEqualTo(1);
    }

    @Test
    void 有上游身份的企业准入以后是双身份_一份档案() {
        long enterpriseId = newCertified();
        as(operator(501), () -> profiles.grantUpstreamIdentity(enterpriseId, EnterpriseSource.SELF_REGISTERED));
        as(operator(501), () -> assertError(() -> service.pauseByOperator(enterpriseId, "没有下游身份"),
                EnterpriseErrorCode.NOT_DOWNSTREAM_ENTERPRISE));

        as(operator(501), () -> service.admit(enterpriseId, EnterpriseSource.PLATFORM_INVITE));

        EnterpriseProfile profile = profiles.require(enterpriseId);
        assertThat(profile.upstream()).isTrue();
        assertThat(profile.downstream()).isTrue();
        assertThat(profile.source()).as("入驻来源不被后来的覆盖").isEqualTo(EnterpriseSource.SELF_REGISTERED);
        assertThat(profile.profileVersion()).isEqualTo(2);
    }

    // ------------------------------------------------------------ 完整走一遍

    @Test
    void 从准入到退出再重新入驻_状态_版本号_事件一步一步对得上() {
        long enterpriseId = admitted();
        delivered.clear();

        AuditActors.runAs(SYSTEM, () -> service.markFirstValidReport(enterpriseId));
        assertStatus(enterpriseId, SectorStatus.NORMAL, 2);
        assertThat(statuses.uploadAccepted(enterpriseId)).isTrue();

        as(downstreamAdmin(enterpriseId), () -> service.pauseByEnterpriseAdmin(true));
        assertStatus(enterpriseId, SectorStatus.PAUSED, 3);
        assertThat(statuses.uploadAccepted(enterpriseId)).isFalse();
        assertThat(captured.last().before()).containsEntry("板块状态", "NORMAL").containsEntry("状态版本号", "2");
        assertThat(captured.last().after()).containsEntry("板块状态", "PAUSED").containsEntry("状态版本号", "3")
                .containsEntry("谁暂停的", "ENTERPRISE");
        assertThat(statuses.find(enterpriseId).orElseThrow().pausedBy()).isEqualTo(StatusActorType.ENTERPRISE);

        as(downstreamAdmin(enterpriseId), () -> service.resumeByEnterpriseAdmin());
        assertStatus(enterpriseId, SectorStatus.NORMAL, 4);

        as(downstreamAdmin(enterpriseId), () -> service.requestExitByEnterpriseAdmin());
        assertStatus(enterpriseId, SectorStatus.EXITING, 5);
        DownstreamStatus exiting = statuses.find(enterpriseId).orElseThrow();
        assertThat(exiting.exitRequestedAt()).isEqualTo(now());
        assertThat(exiting.coolingOffEndsAt()).isEqualTo(now().plusDays(7));
        assertThat(statuses.uploadAccepted(enterpriseId)).isFalse();

        clock.advance(Duration.ofDays(3));
        as(downstreamAdmin(enterpriseId), () -> service.withdrawExitByEnterpriseAdmin());
        assertStatus(enterpriseId, SectorStatus.PAUSED, 6);
        assertThat(statuses.find(enterpriseId).orElseThrow().coolingOffEndsAt()).isNull();

        as(downstreamAdmin(enterpriseId), () -> service.requestExitByEnterpriseAdmin());
        assertStatus(enterpriseId, SectorStatus.EXITING, 7);
        as(downstreamAdmin(enterpriseId), () -> assertError(() -> service.resumeByEnterpriseAdmin(),
                EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED));
        AuditActors.runAs(SYSTEM, () -> assertError(() -> service.completeExit(enterpriseId),
                EnterpriseErrorCode.COOLING_OFF_NOT_ENDED));

        clock.advance(Duration.ofDays(7));
        as(downstreamAdmin(enterpriseId), () -> assertError(() -> service.withdrawExitByEnterpriseAdmin(),
                EnterpriseErrorCode.COOLING_OFF_ENDED));
        AuditActors.runAs(SYSTEM, () -> service.completeExit(enterpriseId));
        assertStatus(enterpriseId, SectorStatus.EXITED, 8);
        as(downstreamAdmin(enterpriseId), () -> assertError(() -> service.requestExitByEnterpriseAdmin(),
                EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED));

        as(operator(501), () -> service.admit(enterpriseId, null));
        assertStatus(enterpriseId, SectorStatus.ONBOARDING, 9);
        DownstreamStatus readmitted = statuses.find(enterpriseId).orElseThrow();
        assertThat(readmitted.exitRequestedAt()).isNull();
        assertThat(readmitted.coolingOffEndsAt()).isNull();

        assertThat(delivered).extracting(SectorStatusChangedEvent::transition).containsExactly(
                SectorTransition.FIRST_VALID_REPORT, SectorTransition.PAUSE, SectorTransition.RESUME,
                SectorTransition.REQUEST_EXIT, SectorTransition.WITHDRAW_EXIT, SectorTransition.REQUEST_EXIT,
                SectorTransition.COMPLETE_EXIT, SectorTransition.READMIT);
        assertThat(delivered).extracting(SectorStatusChangedEvent::statusVersion)
                .containsExactly(2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L);
        assertThat(delivered).extracting(SectorStatusChangedEvent::fromStatus).containsExactly(
                SectorStatus.ONBOARDING, SectorStatus.NORMAL, SectorStatus.PAUSED, SectorStatus.NORMAL,
                SectorStatus.EXITING, SectorStatus.PAUSED, SectorStatus.EXITING, SectorStatus.EXITED);
        // 库里的历史和发出去的一样，而且都标成了已发出
        assertThat(events.historyOf(enterpriseId, 50)).hasSize(9);
        assertThat(events.historyOf(enterpriseId, 50).subList(1, 9)).isEqualTo(delivered);
        assertThat(events.pendingOf(enterpriseId, 50)).isEmpty();
        // 每一步两行留痕（开始、成功），被拒绝的那几次没有动手，不留“开始”
        assertThat(audit.of(AuditAction.ENTERPRISE_STATUS_CHANGE)).hasSize(18);
    }

    // ------------------------------------------------------------ 权限和数据范围

    @Test
    void 企业管理员的入口只动登录的人自己的企业_别的角色和别的端进不来() {
        long mine = normal();
        long other = normal();

        as(downstreamAdmin(mine), () -> service.pauseByEnterpriseAdmin(true));
        assertStatus(mine, SectorStatus.PAUSED, 3);
        assertStatus(other, SectorStatus.NORMAL, 2);

        for (Role role : List.of(Role.DN_DATA, Role.DN_INTEGRATOR, Role.DN_READONLY)) {
            as(downstream(other, role), () -> {
                assertError(() -> service.pauseByEnterpriseAdmin(true), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.requestExitByEnterpriseAdmin(), CommonErrorCode.FORBIDDEN);
            });
        }
        as(upstreamAdmin(other), () -> assertError(() -> service.pauseByEnterpriseAdmin(true),
                CommonErrorCode.FORBIDDEN));
        as(operator(501), () -> {
            assertError(() -> service.pauseByEnterpriseAdmin(true), CommonErrorCode.FORBIDDEN);
            assertError(() -> service.resumeByEnterpriseAdmin(), CommonErrorCode.FORBIDDEN);
            assertError(() -> service.requestExitByEnterpriseAdmin(), CommonErrorCode.FORBIDDEN);
            assertError(() -> service.withdrawExitByEnterpriseAdmin(), CommonErrorCode.FORBIDDEN);
        });
        assertError(() -> service.pauseByEnterpriseAdmin(true), CommonErrorCode.UNAUTHENTICATED);
        assertStatus(other, SectorStatus.NORMAL, 2);
    }

    @Test
    void 企业管理员暂停要已阅读影响提示() {
        long enterpriseId = normal();

        as(downstreamAdmin(enterpriseId), () -> assertError(() -> service.pauseByEnterpriseAdmin(false),
                EnterpriseErrorCode.PAUSE_IMPACT_NOT_ACKNOWLEDGED));

        assertStatus(enterpriseId, SectorStatus.NORMAL, 2);
        assertThat(eventRows(enterpriseId)).hasSize(2);
    }

    @Test
    void 运营暂停和恢复_要有企业管理的操作权限_要写依据_依据留在库里和留痕里_不随事件发出去() {
        long enterpriseId = normal();
        delivered.clear();

        for (Role role : List.of(Role.OP_MASTER, Role.OP_QUALITY, Role.OP_FINANCE, Role.OP_AUDITOR)) {
            as(platform(502, role), () -> assertError(() -> service.pauseByOperator(enterpriseId, "有依据"),
                    CommonErrorCode.FORBIDDEN));
        }
        as(downstreamAdmin(enterpriseId), () -> assertError(() -> service.pauseByOperator(enterpriseId, "有依据"),
                CommonErrorCode.FORBIDDEN));
        as(operator(501), () -> {
            assertError(() -> service.pauseByOperator(enterpriseId, "  "),
                    EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
            assertError(() -> service.pauseByOperator(enterpriseId, "长".repeat(501)),
                    CommonErrorCode.INVALID_FIELD_FORMAT);
        });
        assertStatus(enterpriseId, SectorStatus.NORMAL, 2);

        as(operator(501), () -> service.pauseByOperator(enterpriseId, " 连续三天上传的数量异常，核实期间暂停 "));
        assertStatus(enterpriseId, SectorStatus.PAUSED, 3);
        assertThat(statuses.find(enterpriseId).orElseThrow().pausedBy()).isEqualTo(StatusActorType.OPERATOR);
        assertThat(eventRows(enterpriseId).get(2)).containsEntry("reason", "连续三天上传的数量异常，核实期间暂停")
                .containsEntry("actor_type", "OPERATOR").containsEntry("actor_user_id", 501L);
        assertThat(audit.of(AuditAction.ENTERPRISE_STATUS_CHANGE)).last()
                .satisfies(row -> assertThat(row.event().reason()).isEqualTo("连续三天上传的数量异常，核实期间暂停"));
        assertThat(delivered.get(0).toPayload().toString()).doesNotContain("连续三天").doesNotContain("501");

        // 运营暂停的，企业自己恢复不了；运营恢复也要写依据
        as(downstreamAdmin(enterpriseId), () -> assertError(() -> service.resumeByEnterpriseAdmin(),
                EnterpriseErrorCode.RESUME_BY_OTHER_PARTY));
        as(operator(501), () -> assertError(() -> service.resumeByOperator(enterpriseId, null),
                EnterpriseErrorCode.OPERATOR_REASON_REQUIRED));
        as(platform(503, Role.OP_SUPER), () -> service.resumeByOperator(enterpriseId, "已核实"));
        assertStatus(enterpriseId, SectorStatus.NORMAL, 4);

        // 企业自己暂停的，运营恢复不了
        as(downstreamAdmin(enterpriseId), () -> service.pauseByEnterpriseAdmin(true));
        as(operator(501), () -> assertError(() -> service.resumeByOperator(enterpriseId, "替企业恢复"),
                EnterpriseErrorCode.RESUME_BY_OTHER_PARTY));
        assertStatus(enterpriseId, SectorStatus.PAUSED, 5);
    }

    @Test
    void 首次有效报送和办结退出只能由系统任务触发() {
        long enterpriseId = admitted();

        as(operator(501), () -> assertError(() -> service.markFirstValidReport(enterpriseId),
                CommonErrorCode.FORBIDDEN));
        as(downstreamAdmin(enterpriseId), () -> assertError(() -> service.markFirstValidReport(enterpriseId),
                CommonErrorCode.FORBIDDEN));
        as(operator(501), () -> assertError(() -> service.completeExit(enterpriseId), CommonErrorCode.FORBIDDEN));

        assertStatus(enterpriseId, SectorStatus.ONBOARDING, 1);
    }

    @Test
    void 没有档案和没有下游身份的企业各有明确的错误码() {
        long unknown = NEXT_ENTERPRISE.incrementAndGet();

        as(operator(501), () -> assertError(() -> service.pauseByOperator(unknown, "有依据"),
                EnterpriseErrorCode.ENTERPRISE_NOT_FOUND));
        AuditActors.runAs(SYSTEM, () -> assertError(() -> service.markFirstValidReport(unknown),
                EnterpriseErrorCode.ENTERPRISE_NOT_FOUND));
    }

    @Test
    void 不允许的转换_状态不变_没有事件_没有留痕的开始行() {
        long enterpriseId = admitted();
        int auditRows = audit.rows().size();
        delivered.clear();

        as(downstreamAdmin(enterpriseId), () -> {
            assertError(() -> service.pauseByEnterpriseAdmin(true), EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);
            assertError(() -> service.resumeByEnterpriseAdmin(), EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);
            assertError(() -> service.withdrawExitByEnterpriseAdmin(),
                    EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);
        });
        AuditActors.runAs(SYSTEM, () -> assertError(() -> service.completeExit(enterpriseId),
                EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED));

        assertStatus(enterpriseId, SectorStatus.ONBOARDING, 1);
        assertThat(eventRows(enterpriseId)).hasSize(1);
        assertThat(delivered).isEmpty();
        assertThat(audit.rows()).hasSize(auditRows);
    }

    // ------------------------------------------------------------ 并发

    @Test
    void 带条件更新_同一个旧状态只能改成一次() {
        long enterpriseId = normal();
        DownstreamStatus current = statuses.find(enterpriseId).orElseThrow();
        DownstreamStatus paused = new DownstreamStatus(enterpriseId, SectorStatus.PAUSED, 3, now(),
                StatusActorType.ENTERPRISE, null, null);
        DownstreamStatus exiting = new DownstreamStatus(enterpriseId, SectorStatus.EXITING, 3, now(), null, now(),
                now().plusDays(7));

        assertThat(statuses.transit(current, paused, now())).isTrue();
        assertThat(statuses.transit(current, exiting, now())).as("旧状态已经不是正常了").isFalse();
        assertThat(statuses.transit(current, paused, now())).isFalse();

        assertStatus(enterpriseId, SectorStatus.PAUSED, 3);
    }

    @Test
    void 十个请求同时暂停同一家企业_只有一个成功_只有一个事件() throws Exception {
        long enterpriseId = normal();
        delivered.clear();
        int threads = 10;
        CyclicBarrier barrier = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                long userId = 600 + i;
                Callable<Integer> call = () -> {
                    barrier.await();
                    int[] code = {0};
                    as(operator(userId), () -> {
                        try {
                            service.pauseByOperator(enterpriseId, "并发暂停");
                        } catch (BizException e) {
                            code[0] = e.errorCode().code();
                        }
                    });
                    return code[0];
                };
                results.add(pool.submit(call));
            }
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> result : results) {
                codes.add(result.get());
            }
            assertThat(codes).filteredOn(code -> code == 0).as("成功的只有一个：" + codes).hasSize(1);
            // 没成功的：更新时发现状态已经变了（3663），或者读到的已经是“已暂停”（3662）
            assertThat(codes).filteredOn(code -> code != 0).hasSize(threads - 1).allMatch(
                    code -> code == EnterpriseErrorCode.SECTOR_STATUS_CONFLICT.code()
                            || code == EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED.code());
        } finally {
            pool.shutdownNow();
        }

        assertStatus(enterpriseId, SectorStatus.PAUSED, 3);
        assertThat(eventRows(enterpriseId)).hasSize(3);
        assertThat(delivered).hasSize(1);
        assertThat(audit.of(AuditAction.ENTERPRISE_STATUS_CHANGE).stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS && row.event().summary().contains("暂停")))
                .hasSize(1);
    }

    @Test
    void 读完状态以后被别的请求抢先改了_报状态已经被改过_不多出事件() throws Exception {
        long enterpriseId = normal();
        delivered.clear();
        // 留痕的“开始”正好在“读完状态”和“带条件更新”之间：在这里让另一个请求先把状态改掉
        ExecutorService other = Executors.newSingleThreadExecutor();
        AuditLogger interfering = new ForwardingAuditLogger(audit) {
            private boolean done;

            @Override
            public <T> T call(AuditEvent event, Function<AuditOperation, T> work) {
                if (!done) {
                    done = true;
                    try {
                        other.submit(() -> as(operator(501), () -> service.pauseByOperator(enterpriseId, "抢先暂停")))
                                .get();
                    } catch (InterruptedException | ExecutionException e) {
                        throw new IllegalStateException(e);
                    }
                }
                return super.call(event, work);
            }
        };
        SectorStatusService late = service(events, Optional.of(certification), interfering);
        try {
            as(downstreamAdmin(enterpriseId), () -> assertError(() -> late.requestExitByEnterpriseAdmin(),
                    EnterpriseErrorCode.SECTOR_STATUS_CONFLICT));
        } finally {
            other.shutdownNow();
        }

        assertStatus(enterpriseId, SectorStatus.PAUSED, 3);
        assertThat(statuses.find(enterpriseId).orElseThrow().pausedBy()).isEqualTo(StatusActorType.OPERATOR);
        assertThat(eventRows(enterpriseId)).hasSize(3);
        assertThat(delivered).extracting(SectorStatusChangedEvent::transition).containsExactly(SectorTransition.PAUSE);
        assertThat(audit.of(AuditAction.ENTERPRISE_STATUS_CHANGE)).last().satisfies(row -> {
            assertThat(row.outcome()).isEqualTo(AuditOutcome.FAILURE);
            assertThat(row.errorCode()).isEqualTo(EnterpriseErrorCode.SECTOR_STATUS_CONFLICT.code());
        });
    }

    // ------------------------------------------------------------ 事件可靠

    @Test
    void 事件写不进去_状态也不改() {
        long enterpriseId = normal();
        delivered.clear();
        SectorStatusService broken = service(new ForwardingEventStore(events) {
            @Override
            public void append(SectorStatusChangedEvent event, Long actorUserId, String reason) {
                throw new IllegalStateException("发件箱写不进去");
            }
        }, Optional.of(certification));

        as(downstreamAdmin(enterpriseId), () -> assertThatThrownBy(() -> broken.pauseByEnterpriseAdmin(true))
                .isInstanceOf(IllegalStateException.class));

        assertStatus(enterpriseId, SectorStatus.NORMAL, 2);
        assertThat(eventRows(enterpriseId)).hasSize(2);
        assertThat(delivered).isEmpty();
        assertThat(audit.of(AuditAction.ENTERPRISE_STATUS_CHANGE)).last()
                .satisfies(row -> assertThat(row.outcome()).isEqualTo(AuditOutcome.FAILURE));
    }

    @Test
    void 订阅方当时处理不了_状态照样改成_事件留在发件箱里_补发时发出() {
        long enterpriseId = normal();
        delivered.clear();
        boolean[] down = {true};
        listeners.add(0, event -> {
            if (down[0]) {
                throw new IllegalStateException("订阅方暂时不可用");
            }
        });

        as(downstreamAdmin(enterpriseId), () -> service.pauseByEnterpriseAdmin(true));
        as(downstreamAdmin(enterpriseId), () -> service.resumeByEnterpriseAdmin());

        assertStatus(enterpriseId, SectorStatus.NORMAL, 4);
        assertThat(delivered).isEmpty();
        assertThat(events.pendingOf(enterpriseId, 10)).extracting(SectorStatusChangedEvent::statusVersion)
                .containsExactly(3L, 4L);
        assertThat(eventRows(enterpriseId).get(2)).containsEntry("dispatch_state", 0)
                .containsEntry("claimed_until", null);

        down[0] = false;
        assertThat(dispatcher.redispatch()).isZero();

        assertThat(delivered).extracting(SectorStatusChangedEvent::statusVersion).containsExactly(3L, 4L);
        assertThat(events.pendingOf(enterpriseId, 10)).isEmpty();
        assertThat(eventRows(enterpriseId).get(2)).containsEntry("dispatch_state", 1);
        assertThat((Integer) eventRows(enterpriseId).get(2).get("dispatch_attempts")).isGreaterThanOrEqualTo(2);
    }

    @Test
    void 在调用方的事务里改状态_事务提交以后才发事件_事务回滚了状态和事件都没有() {
        long committed = normal();
        long rolledBack = normal();
        delivered.clear();

        as(operator(501), () -> db.appTransaction().executeWithoutResult(tx -> {
            service.pauseByOperator(committed, "和别的修改一起提交");
            assertThat(delivered).as("事务还没提交，事件不能先发出去").isEmpty();
        }));
        assertThat(delivered).extracting(SectorStatusChangedEvent::enterpriseId).containsExactly(committed);
        assertStatus(committed, SectorStatus.PAUSED, 3);
        assertThat(events.pendingOf(committed, 10)).as("提交以后发出并且标成了已发出").isEmpty();

        delivered.clear();
        as(operator(501), () -> db.appTransaction().executeWithoutResult(tx -> {
            service.pauseByOperator(rolledBack, "后面的修改失败了");
            tx.setRollbackOnly();
        }));
        assertThat(delivered).isEmpty();
        assertStatus(rolledBack, SectorStatus.NORMAL, 2);
        assertThat(eventRows(rolledBack)).hasSize(2);
    }

    @Test
    void 占用_占到了别人就占不到_放开或者过期以后可以再占_发出以后不能再占() throws InterruptedException {
        long enterpriseId = admitted();
        JdbcSectorStatusEventStore store = events;
        listeners.add(0, event -> {
            throw new IllegalStateException("先不发");
        });
        AuditActors.runAs(SYSTEM, () -> service.markFirstValidReport(enterpriseId));

        assertThat(store.claim(enterpriseId, 2, Duration.ofSeconds(60))).isTrue();
        assertThat(store.claim(enterpriseId, 2, Duration.ofSeconds(60))).isFalse();
        store.release(enterpriseId, 2);
        assertThat(store.claim(enterpriseId, 2, Duration.ofMillis(300))).isTrue();
        assertThat(store.claim(enterpriseId, 2, Duration.ofSeconds(60))).isFalse();
        Thread.sleep(600);
        assertThat(store.claim(enterpriseId, 2, Duration.ofSeconds(60))).as("占用过期了").isTrue();
        store.markDispatched(enterpriseId, 2);
        assertThat(store.claim(enterpriseId, 2, Duration.ofSeconds(60))).isFalse();
        assertThat(store.enterprisesWithPending(enterpriseId - 1, 10)).doesNotContain(enterpriseId);
    }

    // ------------------------------------------------------------ 冷静期到期

    @Test
    void 办结到期的退出_只办冷静期已经结束的_以系统任务的名义留痕() {
        long due = normal();
        long another = normal();
        long notDue = normal();
        long withdrawn = normal();
        for (long enterpriseId : List.of(due, another, withdrawn)) {
            as(downstreamAdmin(enterpriseId), () -> service.requestExitByEnterpriseAdmin());
        }
        as(downstreamAdmin(withdrawn), () -> service.withdrawExitByEnterpriseAdmin());
        clock.advance(Duration.ofDays(4));
        as(downstreamAdmin(notDue), () -> service.requestExitByEnterpriseAdmin());
        clock.advance(Duration.ofDays(3));
        audit.clear();

        int completed = service.completeDueExits(100);

        assertThat(completed).isGreaterThanOrEqualTo(2);
        assertStatus(due, SectorStatus.EXITED, 4);
        assertStatus(another, SectorStatus.EXITED, 4);
        assertStatus(notDue, SectorStatus.EXITING, 3);
        assertStatus(withdrawn, SectorStatus.PAUSED, 4);
        assertThat(statuses.uploadAccepted(due)).isFalse();
        assertThat(audit.of(AuditAction.ENTERPRISE_STATUS_CHANGE)).isNotEmpty().allSatisfy(row -> {
            assertThat(row.actor().type()).isEqualTo(AuditActorType.SYSTEM);
            assertThat(row.actor().name()).isEqualTo("enterprise-exit-completion");
        });
        assertThat(service.completeDueExits(100)).isZero();
    }

    // ------------------------------------------------------------ 辅助

    private long newCertified() {
        long enterpriseId = NEXT_ENTERPRISE.incrementAndGet();
        certification.certified(enterpriseId);
        return enterpriseId;
    }

    /** 一家刚准入的企业：入驻中，版本号 1。 */
    private long admitted() {
        long enterpriseId = newCertified();
        as(operator(501), () -> service.admit(enterpriseId, EnterpriseSource.SELF_REGISTERED));
        return enterpriseId;
    }

    /** 一家正常上传的企业：版本号 2。 */
    private long normal() {
        long enterpriseId = admitted();
        AuditActors.runAs(SYSTEM, () -> service.markFirstValidReport(enterpriseId));
        return enterpriseId;
    }

    private LocalDateTime now() {
        return EnterpriseTime.now(clock);
    }

    private void assertStatus(long enterpriseId, SectorStatus expected, long version) {
        DownstreamStatus status = statuses.find(enterpriseId).orElseThrow();
        assertThat(status.status()).as("企业 " + enterpriseId + " 的状态").isEqualTo(expected);
        assertThat(status.statusVersion()).as("企业 " + enterpriseId + " 的版本号").isEqualTo(version);
    }

    private List<Map<String, Object>> eventRows(long enterpriseId) {
        return db.admin().queryForList("SELECT event_id, status_version, transition, actor_type, actor_user_id, "
                + "reason, dispatch_state, dispatch_attempts, claimed_until FROM " + db.tables().event()
                + " WHERE enterprise_id = ? ORDER BY status_version", enterpriseId);
    }

    /** 把调用原样转给真的发件箱，测试里只改其中一个方法。 */
    private static class ForwardingEventStore implements SectorStatusEventStore {

        private final SectorStatusEventStore target;

        ForwardingEventStore(SectorStatusEventStore target) {
            this.target = target;
        }

        @Override
        public void append(SectorStatusChangedEvent event, Long actorUserId, String reason) {
            target.append(event, actorUserId, reason);
        }

        @Override
        public List<SectorStatusChangedEvent> pendingOf(long enterpriseId, int limit) {
            return target.pendingOf(enterpriseId, limit);
        }

        @Override
        public List<Long> enterprisesWithPending(long afterEnterpriseId, int limit) {
            return target.enterprisesWithPending(afterEnterpriseId, limit);
        }

        @Override
        public boolean claim(long enterpriseId, long statusVersion, Duration hold) {
            return target.claim(enterpriseId, statusVersion, hold);
        }

        @Override
        public void markDispatched(long enterpriseId, long statusVersion) {
            target.markDispatched(enterpriseId, statusVersion);
        }

        @Override
        public void release(long enterpriseId, long statusVersion) {
            target.release(enterpriseId, statusVersion);
        }
    }

    /** 把调用原样转给真的留痕，测试里只改其中一个方法。 */
    private static class ForwardingAuditLogger implements AuditLogger {

        private final AuditLogger target;

        ForwardingAuditLogger(AuditLogger target) {
            this.target = target;
        }

        @Override
        public AuditOperation begin(AuditEvent event) {
            return target.begin(event);
        }

        @Override
        public <T> T call(AuditEvent event, Function<AuditOperation, T> work) {
            return target.call(event, work);
        }

        @Override
        public void run(AuditEvent event, Consumer<AuditOperation> work) {
            target.run(event, work);
        }

        @Override
        public void record(AuditEvent event) {
            target.record(event);
        }

        @Override
        public void recordFailure(AuditEvent event, ErrorCode errorCode) {
            target.recordFailure(event, errorCode);
        }
    }
}
