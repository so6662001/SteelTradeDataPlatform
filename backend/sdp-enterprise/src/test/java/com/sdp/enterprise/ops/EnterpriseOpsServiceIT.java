package com.sdp.enterprise.ops;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static com.sdp.enterprise.EnterpriseTestKit.creditCode;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static com.sdp.enterprise.EnterpriseTestKit.operator;
import static com.sdp.enterprise.EnterpriseTestKit.platform;
import static com.sdp.enterprise.EnterpriseTestKit.upstreamAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Role;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseProfileService;
import com.sdp.enterprise.EnterpriseQueries;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.EnterpriseTestKit.CapturingAudit;
import com.sdp.enterprise.EnterpriseTestKit.FakeCertification;
import com.sdp.enterprise.EnterpriseTestKit.TestClock;
import com.sdp.enterprise.EnterpriseTestKit.TestIds;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.buyer.AffiliationBasis;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.buyer.BuyerService;
import com.sdp.enterprise.buyer.MemberRole;
import com.sdp.enterprise.buyer.MemberStatus;
import com.sdp.enterprise.ops.persistence.biz.JdbcIngestQuotaStore;
import com.sdp.enterprise.ops.persistence.biz.JdbcStatusChangeStore;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusEventStore;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusStore;
import com.sdp.enterprise.status.DownstreamStatus;
import com.sdp.enterprise.status.SectorNotice;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorStatusChangedEvent;
import com.sdp.enterprise.status.SectorStatusEventDispatcher;
import com.sdp.enterprise.status.SectorStatusListener;
import com.sdp.enterprise.status.SectorStatusNotifier;
import com.sdp.enterprise.status.SectorStatusService;
import com.sdp.enterprise.status.SectorTransition;
import com.sdp.enterprise.status.StatusActorType;
import com.sdp.ports.certification.CertificationStatus;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

/**
 * 运营侧的三块（状态管理、限流配额、关联企业）在真的 TiDB 上：规则、留痕、事件、通知。
 * 表是照迁移脚本建的临时表（it_entops_svc_ 开头），读写用业务后台服务的真实账号；审计是内存里的替身。
 */
@SdpIntegrationTest
class EnterpriseOpsServiceIT {

    private static final Instant START = Instant.parse("2026-11-30T02:00:00Z");
    private static final AtomicLong NEXT_ENTERPRISE = new AtomicLong(9_560_100L);
    private static final AuditActor SYSTEM = AuditActor.system("it-entops");
    private static final long OPERATOR = 501;
    private static final long REVIEWER = 502;

    private static EnterpriseOpsItDb db;

    private final TestClock clock = new TestClock(START);
    private final FakeCertification certification = new FakeCertification();
    private final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    private final CapturingAudit captured = new CapturingAudit(audit);
    private final List<SectorStatusChangedEvent> delivered = new CopyOnWriteArrayList<>();
    private final List<SectorNotice> notices = new CopyOnWriteArrayList<>();
    private final AtomicReference<IngestQuotaDefaults> defaults =
            new AtomicReference<>(new IngestQuotaDefaults(1200, 1000));

    private boolean pauseEnabled = true;
    private JdbcSectorStatusStore statusStore;
    private JdbcBuyerStore buyerStore;
    private JdbcIngestQuotaStore quotaStore;
    private EnterpriseProfileService profiles;
    private SectorStatusService sectorStatuses;
    private OperatorStatusService statuses;
    private IngestQuotaReader quotaReader;
    private IngestQuotaService quotas;
    private BuyerQueries buyerQueries;
    private AffiliationOpsService affiliations;
    private EnterpriseOpsQueries queries;

    @BeforeAll
    static void createTables() {
        db = EnterpriseOpsItDb.create("it_entops_svc_");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        TestIds ids = new TestIds();
        JdbcEnterpriseStore enterpriseStore = new JdbcEnterpriseStore(db.app(), db.tables());
        statusStore = new JdbcSectorStatusStore(db.app(), db.tables());
        buyerStore = new JdbcBuyerStore(db.app(), db.tables());
        JdbcSectorStatusEventStore eventStore = new JdbcSectorStatusEventStore(db.app(), db.tables());
        // 和应用里的接法一样：状态变更事件交给通知的对应关系，再交给通知组件的接入点
        List<SectorStatusListener> listeners = List.of(delivered::add,
                new SectorStatusNotifier(() -> List.of(notices::add)));
        SectorStatusEventDispatcher dispatcher = new SectorStatusEventDispatcher(eventStore, () -> listeners,
                db.appTransaction(), Duration.ofSeconds(60));
        profiles = new EnterpriseProfileService(enterpriseStore, buyerStore, ids, captured, db.appTransaction(),
                () -> Optional.of(certification), clock);
        sectorStatuses = new SectorStatusService(statusStore, eventStore, dispatcher, profiles, ids, captured,
                db.appTransaction(), clock, Duration.ofDays(7));
        statuses = new OperatorStatusService(sectorStatuses, () -> pauseEnabled, clock);

        quotaStore = new JdbcIngestQuotaStore(db.app(), db.opsTables());
        quotaReader = new IngestQuotaReader(quotaStore, defaults::get);
        EnterpriseQueries enterpriseQueries = new EnterpriseQueries(enterpriseStore, statusStore);
        quotas = new IngestQuotaService(quotaStore, quotaReader, enterpriseQueries, captured, clock);

        buyerQueries = new BuyerQueries(buyerStore);
        BuyerService buyerService = new BuyerService(buyerStore, enterpriseStore, ids, captured, db.appTransaction(),
                clock);
        affiliations = new AffiliationOpsService(buyerService, buyerQueries, buyerStore, enterpriseStore,
                enterpriseQueries);
        queries = new EnterpriseOpsQueries(enterpriseQueries, buyerQueries, statuses, quotaReader,
                new JdbcStatusChangeStore(db.app(), db.opsTables()), captured);
    }

    // ============================================================ 状态管理

    @Test
    void 运营暂停_状态变成已暂停_事件和企业自己暂停的一样_依据和操作人留在两处() {
        long enterpriseId = normal();
        audit.clear();
        delivered.clear();

        DownstreamStatus[] paused = new DownstreamStatus[1];
        as(operator(OPERATOR), () -> paused[0] = statuses.pause(enterpriseId, "连续三天没有报送，电话确认暂停"));

        assertThat(paused[0].status()).isEqualTo(SectorStatus.PAUSED);
        assertThat(paused[0].pausedBy()).isEqualTo(StatusActorType.OPERATOR);
        assertThat(paused[0].statusVersion()).isEqualTo(3);
        assertThat(paused[0].statusChangedAt()).isEqualTo(now());

        // 事件：转换、前后状态和企业自己暂停的一样，只有触发方不同
        assertThat(delivered).singleElement().satisfies(event -> {
            assertThat(event.transition()).isEqualTo(SectorTransition.PAUSE);
            assertThat(event.fromStatus()).isEqualTo(SectorStatus.NORMAL);
            assertThat(event.toStatus()).isEqualTo(SectorStatus.PAUSED);
            assertThat(event.actorType()).isEqualTo(StatusActorType.OPERATOR);
            assertThat(event.pausedBy()).isEqualTo(StatusActorType.OPERATOR);
            assertThat(event.statusVersion()).isEqualTo(3);
        });

        // 企业的状态变更记录：是运营操作的、是谁、依据是什么
        StatusChange change = changesOf(enterpriseId).get(0);
        assertThat(change.transition()).isEqualTo(SectorTransition.PAUSE);
        assertThat(change.operatedBy()).isEqualTo(StatusActorType.OPERATOR);
        assertThat(change.actorUserId()).isEqualTo(OPERATOR);
        assertThat(change.reason()).isEqualTo("连续三天没有报送，电话确认暂停");
        assertThat(change.fromStatus()).isEqualTo(SectorStatus.NORMAL);
        assertThat(change.toStatus()).isEqualTo(SectorStatus.PAUSED);
        assertThat(change.occurredAt()).isEqualTo(now());

        // 审计：填被操作企业、依据、前后状态
        assertThat(audit.of(AuditAction.ENTERPRISE_STATUS_CHANGE)).last().satisfies(row -> {
            assertThat(row.outcome()).isEqualTo(AuditOutcome.SUCCESS);
            assertThat(row.event().targetEnterpriseId()).isEqualTo(enterpriseId);
            assertThat(row.event().reason()).isEqualTo("连续三天没有报送，电话确认暂停");
            assertThat(row.actor().userId()).isEqualTo(OPERATOR);
        });
        assertThat(captured.last().before()).containsEntry("板块状态", "NORMAL");
        assertThat(captured.last().after()).containsEntry("板块状态", "PAUSED");
    }

    @Test
    void 运营暂停_开关关着_不暂停_不留事件() {
        long enterpriseId = normal();
        pauseEnabled = false;
        delivered.clear();

        as(operator(OPERATOR), () -> assertError(() -> statuses.pause(enterpriseId, "连续断传"),
                EnterpriseErrorCode.OPERATOR_PAUSE_DISABLED));

        assertStatus(enterpriseId, SectorStatus.NORMAL, 2);
        assertThat(delivered).isEmpty();
        assertThat(changesOf(enterpriseId)).hasSize(2);
    }

    @Test
    void 运营暂停_开关关着时_没有权限的人看到的是没有权限_不是开关没开() {
        long enterpriseId = normal();
        pauseEnabled = false;

        as(platform(601, Role.OP_AUDITOR), () -> assertError(() -> statuses.pause(enterpriseId, "依据"),
                CommonErrorCode.FORBIDDEN));
    }

    @Test
    void 运营暂停_没写依据_不暂停() {
        long enterpriseId = normal();

        as(operator(OPERATOR), () -> {
            assertError(() -> statuses.pause(enterpriseId, null), EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
            assertError(() -> statuses.pause(enterpriseId, "   "), EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
        });

        assertStatus(enterpriseId, SectorStatus.NORMAL, 2);
    }

    @Test
    void 运营暂停_入驻中_已暂停_退出冷静期_已退出的都不能暂停() {
        long onboarding = admitted();
        long pausedBySelf = pausedByEnterprise();
        long exiting = exiting();
        long exited = exited();

        as(operator(OPERATOR), () -> {
            for (long enterpriseId : List.of(onboarding, pausedBySelf, exiting, exited)) {
                assertError(() -> statuses.pause(enterpriseId, "依据"),
                        EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);
            }
        });

        assertStatus(onboarding, SectorStatus.ONBOARDING, 1);
        assertStatus(pausedBySelf, SectorStatus.PAUSED, 3);
        assertStatus(exiting, SectorStatus.EXITING, 3);
        assertStatus(exited, SectorStatus.EXITED, 4);
    }

    @Test
    void 运营暂停_没有这家企业_报找不到() {
        as(operator(OPERATOR), () -> assertError(() -> statuses.pause(9_569_999L, "依据"),
                EnterpriseErrorCode.ENTERPRISE_NOT_FOUND));
    }

    @Test
    void 运营恢复_运营暂停的恢复为正常_依据留痕_开关关着也能恢复() {
        long enterpriseId = pausedByOperator();
        pauseEnabled = false;
        delivered.clear();

        DownstreamStatus[] resumed = new DownstreamStatus[1];
        as(operator(REVIEWER), () -> resumed[0] = statuses.resume(enterpriseId, "企业已恢复报送"));

        assertThat(resumed[0].status()).isEqualTo(SectorStatus.NORMAL);
        assertThat(resumed[0].pausedBy()).isNull();
        assertThat(resumed[0].statusVersion()).isEqualTo(4);
        assertThat(delivered).singleElement().satisfies(event -> {
            assertThat(event.transition()).isEqualTo(SectorTransition.RESUME);
            assertThat(event.actorType()).isEqualTo(StatusActorType.OPERATOR);
        });
        StatusChange change = changesOf(enterpriseId).get(0);
        assertThat(change.operatedBy()).isEqualTo(StatusActorType.OPERATOR);
        assertThat(change.actorUserId()).isEqualTo(REVIEWER);
        assertThat(change.reason()).isEqualTo("企业已恢复报送");
        assertThat(audit.of(AuditAction.ENTERPRISE_STATUS_CHANGE)).last().satisfies(row -> {
            assertThat(row.event().targetEnterpriseId()).isEqualTo(enterpriseId);
            assertThat(row.event().reason()).isEqualTo("企业已恢复报送");
        });
    }

    @Test
    void 运营恢复_企业自己暂停的运营不能恢复_运营暂停的企业管理员不能恢复() {
        long bySelf = pausedByEnterprise();
        long byOperator = pausedByOperator();

        as(operator(OPERATOR), () -> assertError(() -> statuses.resume(bySelf, "企业来电要求恢复"),
                EnterpriseErrorCode.RESUME_BY_OTHER_PARTY));
        as(downstreamAdmin(byOperator), () -> assertError(() -> sectorStatuses.resumeByEnterpriseAdmin(),
                EnterpriseErrorCode.RESUME_BY_OTHER_PARTY));

        assertStatus(bySelf, SectorStatus.PAUSED, 3);
        assertStatus(byOperator, SectorStatus.PAUSED, 3);
    }

    @Test
    void 运营恢复_没写依据_或者企业不是已暂停_不允许() {
        long byOperator = pausedByOperator();
        long normal = normal();
        long exiting = exiting();

        as(operator(OPERATOR), () -> {
            assertError(() -> statuses.resume(byOperator, " "), EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
            assertError(() -> statuses.resume(normal, "依据"), EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);
            assertError(() -> statuses.resume(exiting, "依据"), EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);
        });

        assertStatus(byOperator, SectorStatus.PAUSED, 3);
    }

    @Test
    void 办理退出_冷静期满了才能办_办结以后是已退出_看得出是运营办的() {
        long enterpriseId = exiting();
        delivered.clear();

        clock.advance(Duration.ofDays(7).minusSeconds(1));
        as(operator(OPERATOR), () -> assertError(() -> statuses.completeExit(enterpriseId, "企业要求尽快退出"),
                EnterpriseErrorCode.COOLING_OFF_NOT_ENDED));
        assertStatus(enterpriseId, SectorStatus.EXITING, 3);

        clock.advance(Duration.ofSeconds(1));
        DownstreamStatus[] exited = new DownstreamStatus[1];
        as(operator(OPERATOR), () -> exited[0] = statuses.completeExit(enterpriseId, "冷静期已满，与企业确认后办结"));

        assertThat(exited[0].status()).isEqualTo(SectorStatus.EXITED);
        assertThat(exited[0].statusVersion()).isEqualTo(4);
        // 事件和到期自动办结的一样：触发方是系统
        assertThat(delivered).singleElement().satisfies(event -> {
            assertThat(event.transition()).isEqualTo(SectorTransition.COMPLETE_EXIT);
            assertThat(event.toStatus()).isEqualTo(SectorStatus.EXITED);
            assertThat(event.actorType()).isEqualTo(StatusActorType.SYSTEM);
        });
        // 状态变更记录里看得出是运营办的、依据是什么
        StatusChange change = changesOf(enterpriseId).get(0);
        assertThat(change.transition()).isEqualTo(SectorTransition.COMPLETE_EXIT);
        assertThat(change.operatedBy()).isEqualTo(StatusActorType.OPERATOR);
        assertThat(change.actorUserId()).isEqualTo(OPERATOR);
        assertThat(change.reason()).isEqualTo("冷静期已满，与企业确认后办结");
        // 审计上的操作人是运营，填被操作企业
        assertThat(audit.of(AuditAction.ENTERPRISE_STATUS_CHANGE)).last().satisfies(row -> {
            assertThat(row.outcome()).isEqualTo(AuditOutcome.SUCCESS);
            assertThat(row.actor().userId()).isEqualTo(OPERATOR);
            assertThat(row.event().targetEnterpriseId()).isEqualTo(enterpriseId);
            assertThat(row.event().reason()).isEqualTo("冷静期已满，与企业确认后办结");
        });
    }

    @Test
    void 办理退出_企业没有申请退出的运营不能替它退出_没写依据不允许_办结以后不能撤回() {
        long normal = normal();
        long paused = pausedByOperator();
        long exited = exited();
        long exiting = exiting();
        clock.advance(Duration.ofDays(8));

        as(operator(OPERATOR), () -> {
            assertError(() -> statuses.completeExit(normal, "依据"),
                    EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);
            assertError(() -> statuses.completeExit(paused, "依据"),
                    EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);
            assertError(() -> statuses.completeExit(exited, "依据"),
                    EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED);
            assertError(() -> statuses.completeExit(exiting, ""), EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
        });
        as(downstreamAdmin(exited), () -> assertError(() -> sectorStatuses.withdrawExitByEnterpriseAdmin(),
                EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED));

        assertStatus(normal, SectorStatus.NORMAL, 2);
        assertStatus(exiting, SectorStatus.EXITING, 3);
        assertStatus(exited, SectorStatus.EXITED, 4);
    }

    @Test
    void 办理退出_到期自动办结的那一条_记录里是系统() {
        long enterpriseId = exiting();
        clock.advance(Duration.ofDays(7));

        AuditActors.runAs(SYSTEM, () -> sectorStatuses.completeExit(enterpriseId));

        StatusChange change = changesOf(enterpriseId).get(0);
        assertThat(change.operatedBy()).isEqualTo(StatusActorType.SYSTEM);
        assertThat(change.actorUserId()).isNull();
    }

    @Test
    void 三个操作_别的平台角色_上游_下游的人都做不了_被拒绝也留痕() {
        long enterpriseId = normal();
        long paused = pausedByOperator();
        long exiting = exiting();
        clock.advance(Duration.ofDays(8));
        audit.clear();

        List<CurrentUser> refused = List.of(platform(601, Role.OP_AUDITOR),
                platform(602, Role.OP_FINANCE), upstreamAdmin(9_560_901L), downstreamAdmin(enterpriseId));
        for (CurrentUser user : refused) {
            as(user, () -> {
                assertError(() -> statuses.pause(enterpriseId, "依据"), CommonErrorCode.FORBIDDEN);
                assertError(() -> statuses.resume(paused, "依据"), CommonErrorCode.FORBIDDEN);
                assertError(() -> statuses.completeExit(exiting, "依据"), CommonErrorCode.FORBIDDEN);
            });
        }

        assertStatus(enterpriseId, SectorStatus.NORMAL, 2);
        assertStatus(paused, SectorStatus.PAUSED, 3);
        assertStatus(exiting, SectorStatus.EXITING, 3);
    }

    @Test
    void 通知_运营暂停和办结退出各发一条池内企业状态异常_恢复不发() {
        long enterpriseId = normal();
        notices.clear();

        as(operator(OPERATOR), () -> statuses.pause(enterpriseId, "连续断传"));
        assertThat(notices).singleElement().satisfies(notice -> {
            assertThat(notice.type()).isEqualTo(SectorNotice.Type.POOL_ENTERPRISE_STATUS_ABNORMAL);
            assertThat(notice.enterpriseId()).isEqualTo(enterpriseId);
            assertThat(notice.status()).isEqualTo(SectorStatus.PAUSED);
        });

        as(operator(OPERATOR), () -> statuses.resume(enterpriseId, "已恢复报送"));
        assertThat(notices).as("恢复在 PRD 08 第 8 节没有对应的通知").hasSize(1);

        as(downstreamAdmin(enterpriseId), () -> sectorStatuses.requestExitByEnterpriseAdmin());
        clock.advance(Duration.ofDays(7));
        notices.clear();
        as(operator(OPERATOR), () -> statuses.completeExit(enterpriseId, "冷静期已满"));
        assertThat(notices).singleElement().satisfies(notice -> {
            assertThat(notice.type()).isEqualTo(SectorNotice.Type.POOL_ENTERPRISE_STATUS_ABNORMAL);
            assertThat(notice.enterpriseId()).isEqualTo(enterpriseId);
            assertThat(notice.status()).isEqualTo(SectorStatus.EXITED);
        });
    }

    @Test
    void 状态变更记录_新的在前_键集翻页_不重不漏_别的企业的不混进来() {
        long enterpriseId = normal();
        long other = pausedByOperator();
        as(operator(OPERATOR), () -> {
            statuses.pause(enterpriseId, "第一次暂停");
            statuses.resume(enterpriseId, "第一次恢复");
            statuses.pause(enterpriseId, "第二次暂停");
        });

        List<StatusChange> all = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            String at = cursor;
            KeysetPage<StatusChange>[] page = new KeysetPage[1];
            as(operator(OPERATOR), () -> page[0] = queries.statusChanges(enterpriseId, at, 2));
            assertThat(page[0].items().size()).isLessThanOrEqualTo(2);
            all.addAll(page[0].items());
            cursor = page[0].nextCursor();
            pages++;
        } while (cursor != null);

        assertThat(pages).isEqualTo(3);
        assertThat(all).extracting(StatusChange::statusVersion).containsExactly(5L, 4L, 3L, 2L, 1L);
        assertThat(all).extracting(StatusChange::transition).containsExactly(SectorTransition.PAUSE,
                SectorTransition.RESUME, SectorTransition.PAUSE, SectorTransition.FIRST_VALID_REPORT,
                SectorTransition.ADMIT);
        assertThat(all).extracting(StatusChange::reason).startsWith("第二次暂停", "第一次恢复", "第一次暂停");
        assertThat(all).allSatisfy(change -> assertThat(change.enterpriseId()).isEqualTo(enterpriseId));
        assertThat(all.get(3).operatedBy()).isEqualTo(StatusActorType.SYSTEM);
        assertThat(changesOf(other)).hasSize(3);
    }

    @Test
    void 状态变更记录_游标不合法报格式错误_查看也留痕_没有权限的看不了() {
        long enterpriseId = normal();
        audit.clear();

        as(operator(OPERATOR), () -> {
            assertError(() -> queries.statusChanges(enterpriseId, "不是游标", 20),
                    CommonErrorCode.INVALID_FIELD_FORMAT);
            assertError(() -> queries.statusChanges(9_569_998L, null, 20), EnterpriseErrorCode.ENTERPRISE_NOT_FOUND);
            queries.statusChanges(enterpriseId, null, 20);
        });
        assertThat(audit.of(AuditAction.DATA_QUERY)).isNotEmpty()
                .allSatisfy(row -> assertThat(row.event().targetEnterpriseId()).isEqualTo(enterpriseId));

        as(downstreamAdmin(enterpriseId), () -> {
            assertError(() -> queries.statusChanges(enterpriseId, null, 20), CommonErrorCode.FORBIDDEN);
            assertError(() -> queries.panel(enterpriseId), CommonErrorCode.FORBIDDEN);
        });
    }

    // ============================================================ 限流配额

    @Test
    void 配额_没调整过的企业跟随平台默认值_表里没有它的行() {
        long enterpriseId = normal();

        IngestQuota quota = quotaReader.quotaOf(enterpriseId);

        assertThat(quota.ratePerMinute()).isEqualTo(1200);
        assertThat(quota.batchMaxRows()).isEqualTo(1000);
        assertThat(quota.rateCustomized()).isFalse();
        assertThat(quota.batchCustomized()).isFalse();
        assertThat(quota.quotaVersion()).isZero();
        assertThat(quotaStore.find(enterpriseId)).isEmpty();

        defaults.set(new IngestQuotaDefaults(600, 2000));
        assertThat(quotaReader.quotaOf(enterpriseId).ratePerMinute()).as("默认值改了，跟着变").isEqualTo(600);
        assertThat(quotaReader.quotaOf(enterpriseId).batchMaxRows()).isEqualTo(2000);
    }

    @Test
    void 配额_运营调整_新值生效_版本号加一_留痕填被操作企业和前后值() {
        long enterpriseId = normal();
        audit.clear();

        IngestQuota[] adjusted = new IngestQuota[1];
        as(operator(OPERATOR), () -> adjusted[0] = quotas.adjust(enterpriseId, 2400, 1000, "企业接入了第二套系统"));

        assertThat(adjusted[0].ratePerMinute()).isEqualTo(2400);
        assertThat(adjusted[0].rateCustomized()).isTrue();
        assertThat(adjusted[0].batchMaxRows()).isEqualTo(1000);
        assertThat(adjusted[0].batchCustomized()).as("和默认值一样的那一项不单独存，以后跟随默认值").isFalse();
        assertThat(adjusted[0].quotaVersion()).isEqualTo(1);
        assertThat(adjusted[0].updatedAt()).isEqualTo(now());
        assertThat(quotaReader.quotaOf(enterpriseId)).isEqualTo(adjusted[0]);
        Map<String, Object> row = db.admin().queryForMap("SELECT rate_per_minute, batch_max_rows, quota_version FROM "
                + db.opsTables().quota() + " WHERE enterprise_id = ?", enterpriseId);
        assertThat(row.get("rate_per_minute")).isEqualTo(2400);
        assertThat(row.get("batch_max_rows")).isNull();

        assertThat(audit.of(AuditAction.INGEST_QUOTA_CHANGE)).last().satisfies(audited -> {
            assertThat(audited.outcome()).isEqualTo(AuditOutcome.SUCCESS);
            assertThat(audited.actor().userId()).isEqualTo(OPERATOR);
            assertThat(audited.event().targetEnterpriseId()).isEqualTo(enterpriseId);
            assertThat(audited.event().objectType()).isEqualTo(IngestQuotaService.OBJECT_INGEST_QUOTA);
            assertThat(audited.event().objectId()).isEqualTo(String.valueOf(enterpriseId));
            assertThat(audited.event().reason()).isEqualTo("企业接入了第二套系统");
        });
        assertThat(captured.last().before()).containsEntry("每分钟调用上限", "1200（跟随平台默认值）")
                .containsEntry("单批最大行数", "1000（跟随平台默认值）").containsEntry("配额版本号", "0");
        assertThat(captured.last().after()).containsEntry("每分钟调用上限", "2400")
                .containsEntry("单批最大行数", "1000（跟随平台默认值）").containsEntry("配额版本号", "1");

        clock.advance(Duration.ofMinutes(5));
        as(operator(REVIEWER), () -> adjusted[0] = quotas.adjust(enterpriseId, 2400, 3000, "单批行数不够用"));
        assertThat(adjusted[0].quotaVersion()).isEqualTo(2);
        assertThat(adjusted[0].batchMaxRows()).isEqualTo(3000);
        assertThat(adjusted[0].updatedAt()).isEqualTo(now());
        assertThat(captured.last().before()).containsEntry("每分钟调用上限", "2400").containsEntry("配额版本号", "1");
        assertThat(captured.last().after()).containsEntry("单批最大行数", "3000").containsEntry("配额版本号", "2");
    }

    @Test
    void 配额_调回默认值_以后跟随默认值() {
        long enterpriseId = normal();
        as(operator(OPERATOR), () -> quotas.adjust(enterpriseId, 2400, 3000, "临时调高"));

        IngestQuota[] back = new IngestQuota[1];
        as(operator(OPERATOR), () -> back[0] = quotas.adjust(enterpriseId, 1200, 1000, "调回默认"));

        assertThat(back[0].rateCustomized()).isFalse();
        assertThat(back[0].batchCustomized()).isFalse();
        assertThat(back[0].quotaVersion()).isEqualTo(2);
        defaults.set(new IngestQuotaDefaults(1800, 1000));
        assertThat(quotaReader.quotaOf(enterpriseId).ratePerMinute()).isEqualTo(1800);
    }

    @Test
    void 配额_超出范围不允许_两头的边界可以_等于默认值总可以() {
        long enterpriseId = normal();

        as(operator(OPERATOR), () -> {
            assertError(() -> quotas.adjust(enterpriseId, 59, 1000, "依据"),
                    EnterpriseErrorCode.INGEST_QUOTA_OUT_OF_RANGE);
            assertError(() -> quotas.adjust(enterpriseId, 6001, 1000, "依据"),
                    EnterpriseErrorCode.INGEST_QUOTA_OUT_OF_RANGE);
            assertError(() -> quotas.adjust(enterpriseId, 1200, 499, "依据"),
                    EnterpriseErrorCode.INGEST_QUOTA_OUT_OF_RANGE);
            assertError(() -> quotas.adjust(enterpriseId, 1200, 5001, "依据"),
                    EnterpriseErrorCode.INGEST_QUOTA_OUT_OF_RANGE);
            assertError(() -> quotas.adjust(enterpriseId, 0, 0, "依据"),
                    EnterpriseErrorCode.INGEST_QUOTA_OUT_OF_RANGE);
        });
        assertThat(quotaStore.find(enterpriseId)).isEmpty();

        as(operator(OPERATOR), () -> {
            assertThat(quotas.adjust(enterpriseId, 60, 500, "下边界").quotaVersion()).isEqualTo(1);
            assertThat(quotas.adjust(enterpriseId, 6000, 5000, "上边界").quotaVersion()).isEqualTo(2);
        });

        // 参数中心的默认值在页面能填的范围外面（每秒 200 次是每分钟 12000 次）：填默认值照样可以
        defaults.set(new IngestQuotaDefaults(12_000, 8000));
        as(operator(OPERATOR), () -> {
            IngestQuota back = quotas.adjust(enterpriseId, 12_000, 8000, "调回默认");
            assertThat(back.rateCustomized()).isFalse();
            assertThat(back.batchCustomized()).isFalse();
        });
    }

    @Test
    void 配额_没写原因_没有变化_不是下游企业_都不允许() {
        long enterpriseId = normal();
        long upstreamOnly = upstream("只有上游身份的钢厂");

        as(operator(OPERATOR), () -> {
            assertError(() -> quotas.adjust(enterpriseId, 2400, 1000, null),
                    EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
            assertError(() -> quotas.adjust(enterpriseId, 2400, 1000, "  "),
                    EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
            assertError(() -> quotas.adjust(enterpriseId, 1200, 1000, "和默认值一样"),
                    EnterpriseErrorCode.INGEST_QUOTA_UNCHANGED);
            assertError(() -> quotas.adjust(upstreamOnly, 2400, 1000, "依据"),
                    EnterpriseErrorCode.ENTERPRISE_NOT_FOUND);
            assertError(() -> quotas.adjust(9_569_997L, 2400, 1000, "依据"),
                    EnterpriseErrorCode.ENTERPRISE_NOT_FOUND);
            quotas.adjust(enterpriseId, 2400, 1000, "调高");
            assertError(() -> quotas.adjust(enterpriseId, 2400, 1000, "再调一次一样的"),
                    EnterpriseErrorCode.INGEST_QUOTA_UNCHANGED);
        });

        assertThat(quotaStore.find(enterpriseId).orElseThrow().quotaVersion()).isEqualTo(1);
        assertThat(quotaStore.find(upstreamOnly)).isEmpty();
    }

    @Test
    void 配额_没有权限的人调不了() {
        long enterpriseId = normal();

        for (CurrentUser user : List.of(platform(601, Role.OP_AUDITOR),
                upstreamAdmin(9_560_901L), downstreamAdmin(enterpriseId))) {
            as(user, () -> assertError(() -> quotas.adjust(enterpriseId, 2400, 1000, "依据"),
                    CommonErrorCode.FORBIDDEN));
        }

        assertThat(quotaStore.find(enterpriseId)).isEmpty();
    }

    @Test
    void 配额_两个人同时改_带着旧版本号的那一个改不成() {
        long enterpriseId = normal();
        as(operator(OPERATOR), () -> quotas.adjust(enterpriseId, 2400, 1000, "调高"));
        IngestQuotaOverride seen = quotaStore.find(enterpriseId).orElseThrow();

        // 两个人都看到版本号 1：第一个改成了，第二个带着版本号 1 去改，一行也改不到
        assertThat(quotaStore.update(new IngestQuotaOverride(enterpriseId, 3000, null, 2, now()),
                seen.quotaVersion())).isTrue();
        assertThat(quotaStore.update(new IngestQuotaOverride(enterpriseId, 3600, null, 2, now()),
                seen.quotaVersion())).isFalse();

        IngestQuotaOverride stored = quotaStore.find(enterpriseId).orElseThrow();
        assertThat(stored.ratePerMinute()).isEqualTo(3000);
        assertThat(stored.quotaVersion()).isEqualTo(2);
        // 第一次调整撞上别人刚插进去的行，同样改不成
        assertThatThrownBy(
                () -> quotaStore.insert(new IngestQuotaOverride(enterpriseId, 1800, null, 1, now())))
                .isInstanceOf(DuplicateKeyException.class);
    }

    // ============================================================ 关联企业

    @Test
    void 关联_在购买主体下新增_名称和信用代码对得上才登记_登记以后待复核_另一个人复核通过才生效() {
        long group = upstream("华北钢铁集团有限公司");
        long trader = downstream("华北钢铁集团物资贸易有限公司");
        long buyerId = buyerIdOf(group);
        audit.clear();

        AffiliationView[] view = new AffiliationView[1];
        as(operator(OPERATOR), () -> view[0] = affiliations.registerUnderBuyer(buyerId, " 华北钢铁集团物资贸易有限公司 ",
                creditCode(trader), MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, "工商登记显示集团持股 100%"));

        assertThat(view[0].member().status()).isEqualTo(MemberStatus.PENDING_REVIEW);
        assertThat(view[0].member().enterpriseId()).isEqualTo(trader);
        assertThat(view[0].member().basis()).isEqualTo(AffiliationBasis.EQUITY);
        assertThat(view[0].member().registeredBy()).isEqualTo(OPERATOR);
        assertThat(view[0].buyer().buyerId()).isEqualTo(buyerId);
        assertThat(view[0].enterprise().name()).isEqualTo("华北钢铁集团物资贸易有限公司");
        assertThat(buyerQueries.affiliationOf(trader)).as("待复核的不算关联企业").isEmpty();
        assertThat(audit.of(AuditAction.BUYER_GROUPING_CHANGE)).last()
                .satisfies(row -> assertThat(row.event().targetEnterpriseId()).isEqualTo(trader));

        long memberId = view[0].member().memberId();
        as(operator(OPERATOR), () -> assertError(() -> affiliations.confirm(memberId),
                EnterpriseErrorCode.AFFILIATION_REVIEW_BY_REGISTRANT));
        as(operator(REVIEWER), () -> view[0] = affiliations.confirm(memberId));

        assertThat(view[0].member().status()).isEqualTo(MemberStatus.ACTIVE);
        assertThat(view[0].member().reviewedBy()).isEqualTo(REVIEWER);
        assertThat(view[0].buyer().buyerId()).isEqualTo(buyerId);
        assertThat(view[0].enterprise().enterpriseId()).isEqualTo(trader);
        assertThat(buyerQueries.affiliationOf(trader).orElseThrow().buyerId()).isEqualTo(buyerId);
        assertThat(buyerQueries.enterpriseIdsOf(buyerId)).as("给披露门槛合并计算留的查询入口")
                .containsExactly(group, trader);
    }

    @Test
    void 关联_在购买主体下新增_名称对不上_信用代码没建档_信用代码不是十八位_购买主体不存在_都不登记() {
        long group = upstream("华北钢铁集团有限公司");
        long trader = downstream("华北钢铁集团物资贸易有限公司");
        long buyerId = buyerIdOf(group);

        as(operator(OPERATOR), () -> {
            assertError(() -> affiliations.registerUnderBuyer(buyerId, "华北钢铁集团物资贸易公司", creditCode(trader),
                    MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null),
                    EnterpriseErrorCode.AFFILIATE_NAME_MISMATCH);
            assertError(() -> affiliations.registerUnderBuyer(buyerId, "华北钢铁集团物资贸易有限公司",
                    creditCode(9_569_996L), MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null),
                    EnterpriseErrorCode.ENTERPRISE_NOT_FOUND);
            assertError(() -> affiliations.registerUnderBuyer(buyerId, "华北钢铁集团物资贸易有限公司", "91T123",
                    MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null),
                    CommonErrorCode.INVALID_FIELD_FORMAT);
            assertError(() -> affiliations.registerUnderBuyer(buyerId, "  ", creditCode(trader),
                    MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null),
                    CommonErrorCode.REQUIRED_FIELD_MISSING);
            assertError(() -> affiliations.registerUnderBuyer(987_654_321L, "华北钢铁集团物资贸易有限公司",
                    creditCode(trader), MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null),
                    EnterpriseErrorCode.BUYER_NOT_FOUND);
        });

        assertThat(buyerQueries.openAffiliationOf(trader)).isEmpty();
    }

    @Test
    void 关联_给下游企业登记所属集团_按全称找到集团的购买主体_登记为关联贸易公司() {
        long group = upstream("华北钢铁集团有限公司");
        upstream("华北钢铁集团有限公司邯郸分公司");
        long trader = downstream("华北钢铁集团物资贸易有限公司");

        AffiliationView[] view = new AffiliationView[1];
        as(operator(OPERATOR), () -> view[0] = affiliations.registerForEnterprise(trader, "华北钢铁集团有限公司",
                AffiliationBasis.SAME_CONTROLLER, null));

        assertThat(view[0].member().status()).isEqualTo(MemberStatus.PENDING_REVIEW);
        assertThat(view[0].member().role()).isEqualTo(MemberRole.AFFILIATED_TRADER);
        assertThat(view[0].member().basis()).isEqualTo(AffiliationBasis.SAME_CONTROLLER);
        assertThat(view[0].buyer().buyerId()).isEqualTo(buyerIdOf(group));
        assertThat(view[0].enterprise().enterpriseId()).isEqualTo(trader);
        assertThat(buyerQueries.openAffiliationOf(trader).orElseThrow().memberId())
                .isEqualTo(view[0].member().memberId());
    }

    @Test
    void 关联_给下游企业登记所属集团_找不到_同名不止一家_那家不是上游_这家不是下游_已经登记过_都不登记() {
        long group = upstream("华北钢铁集团有限公司");
        long trader = downstream("华北钢铁集团物资贸易有限公司");
        long otherTrader = downstream("只做贸易的有限公司");
        upstream("同名钢铁有限公司");
        upstream("同名钢铁有限公司");

        as(operator(OPERATOR), () -> {
            assertError(() -> affiliations.registerForEnterprise(trader, "华北钢铁集团", AffiliationBasis.EQUITY,
                    null), EnterpriseErrorCode.GROUP_ENTERPRISE_NOT_FOUND);
            assertError(() -> affiliations.registerForEnterprise(trader, "同名钢铁有限公司", AffiliationBasis.EQUITY,
                    null), EnterpriseErrorCode.GROUP_ENTERPRISE_AMBIGUOUS);
            assertError(() -> affiliations.registerForEnterprise(trader, "只做贸易的有限公司",
                    AffiliationBasis.EQUITY, null), EnterpriseErrorCode.NOT_UPSTREAM_ENTERPRISE);
            assertError(() -> affiliations.registerForEnterprise(group, "同名钢铁有限公司", AffiliationBasis.EQUITY,
                    null), EnterpriseErrorCode.ENTERPRISE_NOT_FOUND);
            assertError(() -> affiliations.registerForEnterprise(trader, " ", AffiliationBasis.EQUITY, null),
                    CommonErrorCode.REQUIRED_FIELD_MISSING);
        });
        assertThat(buyerQueries.openAffiliationOf(trader)).isEmpty();

        as(operator(OPERATOR), () -> {
            affiliations.registerForEnterprise(trader, "华北钢铁集团有限公司", AffiliationBasis.EQUITY, null);
            assertError(() -> affiliations.registerForEnterprise(trader, "华北钢铁集团有限公司",
                    AffiliationBasis.EQUITY, null), EnterpriseErrorCode.AFFILIATION_ALREADY_OPEN);
        });
        assertThat(buyerQueries.openAffiliationOf(otherTrader)).isEmpty();
    }

    @Test
    void 关联_复核不通过必须写依据_写了以后这条登记结束() {
        long group = upstream("华北钢铁集团有限公司");
        long trader = downstream("华北钢铁集团物资贸易有限公司");
        long memberId = pending(group, trader);

        as(operator(REVIEWER), () -> {
            assertError(() -> affiliations.reject(memberId, null), EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
            assertError(() -> affiliations.reject(memberId, "  "), EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
        });
        assertThat(buyerQueries.openAffiliationOf(trader)).isPresent();

        AffiliationView[] view = new AffiliationView[1];
        as(operator(REVIEWER), () -> view[0] = affiliations.reject(memberId, "工商登记上查不到股权关系"));

        assertThat(view[0].member().status()).isEqualTo(MemberStatus.REJECTED);
        assertThat(view[0].member().endReason()).isEqualTo("工商登记上查不到股权关系");
        assertThat(view[0].member().reviewedBy()).isEqualTo(REVIEWER);
        assertThat(buyerQueries.openAffiliationOf(trader)).isEmpty();
        assertThat(audit.of(AuditAction.BUYER_GROUPING_CHANGE)).last().satisfies(row -> {
            assertThat(row.event().targetEnterpriseId()).isEqualTo(trader);
            assertThat(row.event().reason()).isEqualTo("工商登记上查不到股权关系");
        });
    }

    @Test
    void 关联_解除已生效的必须写依据_解除以后不再算关联企业_留痕填被操作企业() {
        long group = upstream("华北钢铁集团有限公司");
        long trader = downstream("华北钢铁集团物资贸易有限公司");
        long memberId = pending(group, trader);
        as(operator(REVIEWER), () -> affiliations.confirm(memberId));

        as(operator(OPERATOR), () -> {
            assertError(() -> affiliations.remove(memberId, null), EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
            assertError(() -> affiliations.remove(memberId, ""), EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
        });
        assertThat(buyerQueries.affiliationOf(trader)).isPresent();

        AffiliationView[] view = new AffiliationView[1];
        as(operator(OPERATOR), () -> view[0] = affiliations.remove(memberId, "集团已转让全部股权"));

        assertThat(view[0].member().status()).isEqualTo(MemberStatus.REMOVED);
        assertThat(view[0].member().endReason()).isEqualTo("集团已转让全部股权");
        assertThat(view[0].member().endedBy()).isEqualTo(OPERATOR);
        assertThat(view[0].member().endedAt()).isEqualTo(now());
        assertThat(buyerQueries.affiliationOf(trader)).isEmpty();
        assertThat(buyerQueries.enterpriseIdsOf(buyerIdOf(group))).containsExactly(group);
        assertThat(audit.of(AuditAction.BUYER_GROUPING_CHANGE)).last().satisfies(row -> {
            assertThat(row.outcome()).isEqualTo(AuditOutcome.SUCCESS);
            assertThat(row.event().targetEnterpriseId()).isEqualTo(trader);
            assertThat(row.event().reason()).isEqualTo("集团已转让全部股权");
        });
        as(operator(OPERATOR), () -> assertError(() -> affiliations.remove(memberId, "再解除一次"),
                EnterpriseErrorCode.AFFILIATION_STATE_NOT_ALLOWED));
    }

    @Test
    void 关联_撤回还没复核的登记可以不写依据_没有这条登记报找不到() {
        long group = upstream("华北钢铁集团有限公司");
        long trader = downstream("华北钢铁集团物资贸易有限公司");
        long memberId = pending(group, trader);

        AffiliationView[] view = new AffiliationView[1];
        as(operator(OPERATOR), () -> view[0] = affiliations.remove(memberId, null));

        assertThat(view[0].member().status()).isEqualTo(MemberStatus.REMOVED);
        assertThat(buyerQueries.openAffiliationOf(trader)).isEmpty();
        as(operator(OPERATOR), () -> {
            assertError(() -> affiliations.remove(123_456_789L, "依据"), EnterpriseErrorCode.AFFILIATION_NOT_FOUND);
            assertError(() -> affiliations.confirm(123_456_789L), EnterpriseErrorCode.AFFILIATION_NOT_FOUND);
            assertError(() -> affiliations.reject(123_456_789L, "依据"), EnterpriseErrorCode.AFFILIATION_NOT_FOUND);
        });
    }

    @Test
    void 关联_没有权限的人登记不了_复核不了_解除不了() {
        long group = upstream("华北钢铁集团有限公司");
        long trader = downstream("华北钢铁集团物资贸易有限公司");
        long other = downstream("另一家贸易有限公司");
        long memberId = pending(group, trader);
        long buyerId = buyerIdOf(group);

        for (CurrentUser user : List.of(platform(601, Role.OP_AUDITOR),
                upstreamAdmin(group), downstreamAdmin(trader))) {
            as(user, () -> {
                assertError(() -> affiliations.registerUnderBuyer(buyerId, "另一家贸易有限公司", creditCode(other),
                        MemberRole.AFFILIATED_TRADER, AffiliationBasis.EQUITY, null), CommonErrorCode.FORBIDDEN);
                assertError(() -> affiliations.registerForEnterprise(other, "华北钢铁集团有限公司",
                        AffiliationBasis.EQUITY, null), CommonErrorCode.FORBIDDEN);
                assertError(() -> affiliations.confirm(memberId), CommonErrorCode.FORBIDDEN);
                assertError(() -> affiliations.reject(memberId, "依据"), CommonErrorCode.FORBIDDEN);
                assertError(() -> affiliations.remove(memberId, "依据"), CommonErrorCode.FORBIDDEN);
            });
        }

        assertThat(buyerQueries.openAffiliationOf(trader).orElseThrow().status())
                .isEqualTo(MemberStatus.PENDING_REVIEW);
        assertThat(buyerQueries.openAffiliationOf(other)).isEmpty();
    }

    // ============================================================ 操作面板

    @Test
    void 面板_状态_能做的操作_配额_关联关系都在_查看留痕填被操作企业() {
        long group = upstream("华北钢铁集团有限公司");
        long trader = downstream("华北钢铁集团物资贸易有限公司");
        AuditActors.runAs(SYSTEM, () -> sectorStatuses.markFirstValidReport(trader));
        long memberId = pending(group, trader);
        as(operator(OPERATOR), () -> quotas.adjust(trader, 600, 1000, "企业系统承受不了"));
        audit.clear();

        EnterpriseOpsQueries.Panel[] panel = new EnterpriseOpsQueries.Panel[1];
        as(operator(OPERATOR), () -> panel[0] = queries.panel(trader));

        assertThat(panel[0].enterprise().profile().enterpriseId()).isEqualTo(trader);
        assertThat(panel[0].enterprise().status().status()).isEqualTo(SectorStatus.NORMAL);
        assertThat(panel[0].availableActions()).containsExactly(OperatorStatusAction.PAUSE);
        assertThat(panel[0].operatorPauseEnabled()).isTrue();
        assertThat(panel[0].quota().ratePerMinute()).isEqualTo(600);
        assertThat(panel[0].quota().quotaVersion()).isEqualTo(1);
        assertThat(panel[0].affiliation().member().memberId()).isEqualTo(memberId);
        assertThat(panel[0].affiliation().member().status()).isEqualTo(MemberStatus.PENDING_REVIEW);
        assertThat(panel[0].affiliation().buyer().name()).isEqualTo("华北钢铁集团有限公司");
        assertThat(audit.of(AuditAction.DATA_QUERY)).singleElement().satisfies(row -> {
            assertThat(row.event().targetEnterpriseId()).isEqualTo(trader);
            assertThat(row.actor().userId()).isEqualTo(OPERATOR);
        });

        pauseEnabled = false;
        as(operator(OPERATOR), () -> panel[0] = queries.panel(trader));
        assertThat(panel[0].availableActions()).isEmpty();
        assertThat(panel[0].operatorPauseEnabled()).isFalse();
    }

    @Test
    void 面板_没有关联关系的企业那一项为空_不是下游企业报找不到() {
        long enterpriseId = normal();
        long upstreamOnly = upstream("只有上游身份的钢厂");

        EnterpriseOpsQueries.Panel[] panel = new EnterpriseOpsQueries.Panel[1];
        as(operator(OPERATOR), () -> panel[0] = queries.panel(enterpriseId));

        assertThat(panel[0].affiliation()).isNull();
        assertThat(panel[0].quota().quotaVersion()).isZero();
        as(operator(OPERATOR), () -> {
            assertError(() -> queries.panel(upstreamOnly), EnterpriseErrorCode.ENTERPRISE_NOT_FOUND);
            assertError(() -> queries.panel(9_569_995L), EnterpriseErrorCode.ENTERPRISE_NOT_FOUND);
        });
    }

    // ------------------------------------------------------------ 造数据

    private long newCertified() {
        long enterpriseId = NEXT_ENTERPRISE.incrementAndGet();
        certification.certified(enterpriseId);
        return enterpriseId;
    }

    /** 入驻中，版本号 1。 */
    private long admitted() {
        long enterpriseId = newCertified();
        as(operator(OPERATOR), () -> sectorStatuses.admit(enterpriseId, EnterpriseSource.SELF_REGISTERED));
        return enterpriseId;
    }

    /** 正常，版本号 2。 */
    private long normal() {
        long enterpriseId = admitted();
        AuditActors.runAs(SYSTEM, () -> sectorStatuses.markFirstValidReport(enterpriseId));
        return enterpriseId;
    }

    /** 企业自己暂停的，版本号 3。 */
    private long pausedByEnterprise() {
        long enterpriseId = normal();
        as(downstreamAdmin(enterpriseId), () -> sectorStatuses.pauseByEnterpriseAdmin(true));
        return enterpriseId;
    }

    /** 运营暂停的，版本号 3。 */
    private long pausedByOperator() {
        long enterpriseId = normal();
        as(operator(OPERATOR), () -> sectorStatuses.pauseByOperator(enterpriseId, "造数据：运营暂停"));
        return enterpriseId;
    }

    /** 退出冷静期，刚申请的，版本号 3。 */
    private long exiting() {
        long enterpriseId = normal();
        as(downstreamAdmin(enterpriseId), () -> sectorStatuses.requestExitByEnterpriseAdmin());
        return enterpriseId;
    }

    /** 已退出，版本号 4。造的时候把申请退出的时间和冷静期直接改到八天前，不拨时钟。 */
    private long exited() {
        long enterpriseId = exiting();
        db.admin().update("UPDATE " + db.tables().status() + " SET exit_requested_at = ?, cooling_off_ends_at = ? "
                + "WHERE enterprise_id = ?", now().minusDays(8), now().minusDays(1), enterpriseId);
        AuditActors.runAs(SYSTEM, () -> sectorStatuses.completeExit(enterpriseId));
        return enterpriseId;
    }

    /** 一家有上游身份的企业（有自己的购买主体），名称照给的。 */
    private long upstream(String name) {
        long enterpriseId = NEXT_ENTERPRISE.incrementAndGet();
        certification.put(enterpriseId, name, creditCode(enterpriseId),
                CertificationStatus.CERTIFIED);
        as(operator(OPERATOR), () -> profiles.grantUpstreamIdentity(enterpriseId, null));
        return enterpriseId;
    }

    /** 一家下游企业（入驻中），名称照给的。 */
    private long downstream(String name) {
        long enterpriseId = NEXT_ENTERPRISE.incrementAndGet();
        certification.put(enterpriseId, name, creditCode(enterpriseId), CertificationStatus.CERTIFIED);
        as(operator(OPERATOR), () -> sectorStatuses.admit(enterpriseId, EnterpriseSource.MILL_REFERRAL));
        return enterpriseId;
    }

    private long buyerIdOf(long enterpriseId) {
        return buyerStore.findBuyerByPrincipal(enterpriseId).orElseThrow().buyerId();
    }

    /** 由 OPERATOR 登记一条待复核的关联关系，返回它的标识。 */
    private long pending(long group, long trader) {
        long[] memberId = new long[1];
        as(operator(OPERATOR), () -> memberId[0] = affiliations.registerUnderBuyer(buyerIdOf(group),
                profiles.require(trader).name(), creditCode(trader), MemberRole.AFFILIATED_TRADER,
                AffiliationBasis.EQUITY, null).member().memberId());
        return memberId[0];
    }

    private List<StatusChange> changesOf(long enterpriseId) {
        List<StatusChange>[] items = new List[1];
        as(operator(OPERATOR), () -> items[0] = queries.statusChanges(enterpriseId, null, 100).items());
        return items[0];
    }

    private LocalDateTime now() {
        return EnterpriseTime.now(clock);
    }

    private void assertStatus(long enterpriseId, SectorStatus expected, long version) {
        DownstreamStatus status = statusStore.find(enterpriseId).orElseThrow();
        assertThat(status.status()).as("企业 " + enterpriseId + " 的状态").isEqualTo(expected);
        assertThat(status.statusVersion()).as("企业 " + enterpriseId + " 的状态版本号").isEqualTo(version);
    }
}
