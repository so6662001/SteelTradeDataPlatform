package com.sdp.access.setting;

import static com.sdp.access.AccessTestKit.admin;
import static com.sdp.access.AccessTestKit.as;
import static com.sdp.access.AccessTestKit.assertError;
import static com.sdp.access.AccessTestKit.call;
import static com.sdp.access.AccessTestKit.downstream;
import static com.sdp.access.AccessTestKit.operator;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.sdp.access.AccessEnv;
import com.sdp.access.AccessTestKit.CapturingAudit;
import com.sdp.access.AccessTestKit.TestClock;
import com.sdp.access.AccessTestKit.TestIds;
import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.setting.UploadGrainService.Overview;
import com.sdp.access.setting.UploadGrainService.SourceGrain;
import com.sdp.access.setting.UploadSettingQueryService.Snapshot;
import com.sdp.access.setting.persistence.biz.JdbcUploadGrainSwitchStore;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Role;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.paging.KeysetPage;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 上传粒度的全部规则在真的 TiDB 上：按来源系统看粒度、提交切换、撤销、到生效业务日期生效、频率上限、
 * 切换日前后各取到哪个粒度、并发、通知、留痕、给 ERP 的设置查询。
 * 表是照迁移脚本建的临时表（it_ups_svc_ 开头），读写用业务后台服务的真实账号；审计、通知是内存里的替身。
 * 企业标识在这条线专用的 9640000 到 9644999 里。
 */
@SdpIntegrationTest
class UploadGrainServiceIT {

    /** 东八区 2026-12-01 10:00。 */
    private static final Instant START = Instant.parse("2026-12-01T02:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);
    private static final LocalDate TOMORROW = TODAY.plusDays(1);
    private static final LocalDateTime REGISTERED = LocalDateTime.of(2026, 9, 21, 9, 5);
    private static final long E1 = 9_640_101L;
    private static final long E2 = 9_640_102L;
    private static final String HQ = "SRC-HQ";
    private static final String WX = "SRC-WX";

    private static UploadSettingItDb db;

    private final TestClock clock = new TestClock(START);
    private final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    private final CapturingAudit captured = new CapturingAudit(audit);
    private final InMemoryNotificationPublisher notify = new InMemoryNotificationPublisher();
    private final AtomicInteger maxPerMonth = new AtomicInteger(1);
    private final AtomicReference<Runnable> beforeTx = new AtomicReference<>();
    private final AtomicReference<UploadSettingPrice> price = new AtomicReference<>(UploadSettingPrice.OFF);

    private JdbcUploadGrainSwitchStore store;
    private UploadGrainService service;
    private UploadGrainActivator activator;
    private UploadGrainReader reader;
    private UploadSettingQueryService settings;

    @BeforeAll
    static void createTables() {
        db = UploadSettingItDb.create("it_ups_svc_");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        db.registerSource(9_640_101_001L, E1, AccessEnv.PROD, HQ, "总部 ERP", REGISTERED);
        db.registerSource(9_640_101_002L, E1, AccessEnv.PROD, WX, "无锡分公司进销存", REGISTERED.plusDays(1));
        db.registerSource(9_640_101_003L, E1, AccessEnv.SANDBOX, HQ, "总部 ERP", REGISTERED.plusDays(2));
        db.registerSource(9_640_102_001L, E2, AccessEnv.PROD, HQ, "二号企业的 ERP", REGISTERED);
        db.registerSource(9_640_102_002L, E2, AccessEnv.PROD, "SRC-E2", "二号企业的另一套", REGISTERED);
        store = db.switchStore();
        JdbcAccessAppStore apps = db.appStore();
        // 事务开始以前可以插进一段别的操作，用来摆出“读到以后、更新之前被别人改了”的局面
        TransactionOperations tx = new TransactionOperations() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                Runnable hook = beforeTx.getAndSet(null);
                if (hook != null) {
                    hook.run();
                }
                return db.appTransaction().execute(action);
            }
        };
        service = new UploadGrainService(store, apps, tx, captured, new TestIds(), maxPerMonth::get, clock);
        activator = new UploadGrainActivator(store, db.appTransaction(), captured, notify, clock);
        reader = new UploadGrainReader(store);
        settings = new UploadSettingQueryService(apps, store, (enterpriseId, env, source) -> price.get(), clock);
    }

    // ------------------------------------------------------------------ 小工具

    private UploadGrainSwitch submit(long enterpriseId, AccessEnv env, String source, UploadGrain to,
            LocalDate effective) {
        return call(admin(enterpriseId), () -> service.submit(env, source, to, effective));
    }

    private SourceGrain source(long enterpriseId, AccessEnv env, String source) {
        return call(admin(enterpriseId), () -> service.overview(env)).sources().stream()
                .filter(each -> each.sourceSystem().equals(source)).findFirst().orElseThrow();
    }

    private UploadGrainSwitch stored(long switchId) {
        return store.find(switchId).orElseThrow();
    }

    private long rows() {
        return db.admin().queryForObject("SELECT COUNT(switch_id) FROM " + db.switchTable(), Long.class);
    }

    /** 把时钟拨到东八区这一天的这个钟点。 */
    private void at(LocalDate day, int hour) {
        clock.set(day.atTime(hour, 0).atZone(com.sdp.access.AccessTime.ZONE).toInstant());
    }

    // ------------------------------------------------------------------ 看粒度

    @Test
    void 没有切换过的来源系统是行级_生效业务日期是登记来源系统的那一天_按来源系统编码排() {
        Overview overview = call(admin(E1), () -> service.overview(AccessEnv.PROD));
        assertThat(overview.env()).isEqualTo(AccessEnv.PROD);
        assertThat(overview.today()).isEqualTo(TODAY);
        assertThat(overview.earliestEffectiveDate()).isEqualTo(TOMORROW);
        assertThat(overview.maxSwitchesPerMonth()).isEqualTo(1);
        assertThat(overview.sources()).extracting(SourceGrain::sourceSystem).containsExactly(HQ, WX);
        SourceGrain hq = overview.sources().get(0);
        assertThat(hq.sourceSystemName()).isEqualTo("总部 ERP");
        assertThat(hq.grain()).isEqualTo(UploadGrain.LINE);
        assertThat(hq.grainEffectiveFrom()).isEqualTo(LocalDate.of(2026, 9, 21));
        assertThat(hq.pendingSwitch()).isNull();
        assertThat(hq.switchesThisMonth()).isZero();
        assertThat(hq.canSwitch()).isTrue();
        assertThat(overview.sources().get(1).grainEffectiveFrom()).isEqualTo(LocalDate.of(2026, 9, 22));
        assertThat(rows()).as("看一眼不会往表里写东西").isZero();
    }

    @Test
    void 正式环境和沙箱环境各设各的_别家企业的看不到也动不了() {
        UploadGrainSwitch prod = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TOMORROW);

        assertThat(source(E1, AccessEnv.PROD, HQ).pendingSwitch().switchId()).isEqualTo(prod.switchId());
        assertThat(source(E1, AccessEnv.SANDBOX, HQ).pendingSwitch()).isNull();
        assertThat(source(E1, AccessEnv.SANDBOX, HQ).canSwitch()).isTrue();
        assertThat(source(E1, AccessEnv.PROD, WX).canSwitch()).as("另一个来源系统不受影响").isTrue();
        // 同名的来源系统在另一家企业是另一回事
        assertThat(source(E2, AccessEnv.PROD, HQ).pendingSwitch()).isNull();
        assertThat(source(E2, AccessEnv.PROD, HQ).switchesThisMonth()).isZero();
        assertThat(call(admin(E2), () -> service.page(AccessEnv.PROD, null, null, 20)).items()).isEmpty();
        as(admin(E2), () -> assertError(() -> service.cancel(prod.switchId()),
                UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_NOT_FOUND));
        // 别家企业才有的来源系统，自己提交不了
        as(admin(E1), () -> assertError(
                () -> service.submit(AccessEnv.PROD, "SRC-E2", UploadGrain.DAILY_SUMMARY, TOMORROW),
                UploadSettingErrorCode.UPLOAD_SETTING_SOURCE_NOT_FOUND));
        // 沙箱里没有无锡的应用
        as(admin(E1), () -> assertError(
                () -> service.submit(AccessEnv.SANDBOX, WX, UploadGrain.DAILY_SUMMARY, TOMORROW),
                UploadSettingErrorCode.UPLOAD_SETTING_SOURCE_NOT_FOUND));
        assertThat(stored(prod.switchId()).status()).isEqualTo(UploadGrainSwitchStatus.PENDING);
        assertThat(rows()).isEqualTo(1);

        // 沙箱里提交的，正式环境的时间线不受影响
        submit(E1, AccessEnv.SANDBOX, HQ, UploadGrain.DAILY_SUMMARY, TOMORROW.plusDays(3));
        assertThat(reader.grainAt(E1, AccessEnv.PROD, HQ, TOMORROW.plusDays(5))).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(reader.grainAt(E1, AccessEnv.SANDBOX, HQ, TOMORROW)).isEqualTo(UploadGrain.LINE);
        assertThat(reader.grainAt(E1, AccessEnv.SANDBOX, HQ, TOMORROW.plusDays(3)))
                .isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(reader.grainAt(E2, AccessEnv.PROD, HQ, TOMORROW.plusDays(5))).isEqualTo(UploadGrain.LINE);
    }

    // ------------------------------------------------------------------ 权限

    @Test
    void 只有企业管理员能提交和撤销_数据管理员和接口对接员只能看_只读成员和别的端的人进不来() {
        UploadGrainSwitch pending = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TOMORROW);
        for (Role role : List.of(Role.DN_DATA, Role.DN_INTEGRATOR)) {
            as(downstream(E1, role), () -> {
                assertThat(service.overview(AccessEnv.PROD).sources()).hasSize(2);
                assertThat(service.page(AccessEnv.PROD, null, null, 20).items()).hasSize(1);
                assertError(() -> service.submit(AccessEnv.PROD, WX, UploadGrain.DAILY_SUMMARY, TOMORROW),
                        CommonErrorCode.FORBIDDEN);
                assertError(() -> service.cancel(pending.switchId()), CommonErrorCode.FORBIDDEN);
            });
        }
        CurrentUser upstream = new CurrentUser(9_640_901L, E1, PortalSide.UPSTREAM, Set.of(Role.UP_ADMIN.code()),
                "up-admin", "厂家管理员");
        for (CurrentUser nobody : List.of(downstream(E1, Role.DN_READONLY), operator(9_640_902L), upstream)) {
            as(nobody, () -> {
                assertError(() -> service.overview(AccessEnv.PROD), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.page(AccessEnv.PROD, null, null, 20), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.submit(AccessEnv.PROD, WX, UploadGrain.DAILY_SUMMARY, TOMORROW),
                        CommonErrorCode.FORBIDDEN);
                assertError(() -> service.cancel(pending.switchId()), CommonErrorCode.FORBIDDEN);
            });
        }
        assertError(() -> service.overview(AccessEnv.PROD), CommonErrorCode.UNAUTHENTICATED);
        assertThat(rows()).isEqualTo(1);
        assertThat(stored(pending.switchId()).status()).isEqualTo(UploadGrainSwitchStatus.PENDING);
    }

    // ------------------------------------------------------------------ 提交

    @Test
    void 提交以后是待生效_原粒度和新粒度_提交人_时间都记下来_留痕() {
        UploadGrainSwitch pending = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));

        UploadGrainSwitch row = stored(pending.switchId());
        assertThat(row).isEqualTo(pending);
        assertThat(row.enterpriseId()).isEqualTo(E1);
        assertThat(row.env()).isEqualTo(AccessEnv.PROD);
        assertThat(row.sourceSystem()).isEqualTo(HQ);
        assertThat(row.fromGrain()).isEqualTo(UploadGrain.LINE);
        assertThat(row.toGrain()).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(row.effectiveDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(row.status()).isEqualTo(UploadGrainSwitchStatus.PENDING);
        assertThat(row.submittedBy()).isEqualTo(admin(E1).userId());
        assertThat(row.submittedByName()).isEqualTo("下游成员");
        assertThat(row.submittedAt()).isEqualTo(LocalDateTime.of(2026, 12, 1, 10, 0));
        assertThat(row.cancelledBy()).isNull();
        assertThat(row.cancelledAt()).isNull();
        assertThat(row.activatedAt()).isNull();
        assertThat(db.admin().queryForObject("SELECT pending_marker FROM " + db.switchTable()
                + " WHERE switch_id = ?", Integer.class, pending.switchId())).isEqualTo(1);

        SourceGrain hq = source(E1, AccessEnv.PROD, HQ);
        assertThat(hq.grain()).as("还没到生效业务日期，现在还是行级").isEqualTo(UploadGrain.LINE);
        assertThat(hq.grainEffectiveFrom()).isEqualTo(LocalDate.of(2026, 9, 21));
        assertThat(hq.pendingSwitch()).isEqualTo(pending);
        assertThat(hq.switchesThisMonth()).isEqualTo(1);
        assertThat(hq.canSwitch()).isFalse();

        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.UPLOAD_SETTING_CHANGE);
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(rows.get(0).actor().type()).isEqualTo(AuditActorType.USER);
        assertThat(rows.get(0).actor().userId()).isEqualTo(admin(E1).userId());
        assertThat(rows.get(0).event().objectType()).isEqualTo("UPLOAD_GRAIN_SWITCH");
        assertThat(rows.get(0).event().objectId()).isEqualTo(String.valueOf(pending.switchId()));
        assertThat(rows.get(0).event().summary()).isEqualTo("提交上传粒度切换");
        assertThat(captured.last().before()).containsEntry("来源系统", HQ).containsEntry("环境", "PROD")
                .containsEntry("粒度", "LINE");
        assertThat(captured.last().after()).containsEntry("原粒度", "LINE").containsEntry("新粒度", "DAILY_SUMMARY")
                .containsEntry("生效业务日期", "2026-12-10").containsEntry("状态", "PENDING");
        assertThat(notify.published()).as("提交不发通知：PRD 08 第 8 节只有“粒度切换已生效”").isEmpty();
    }

    @Test
    void 生效业务日期不早于明天_今天和以前的都不收_明天的收() {
        as(admin(E1), () -> {
            assertError(() -> service.submit(AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY),
                    UploadSettingErrorCode.UPLOAD_GRAIN_EFFECTIVE_DATE_TOO_EARLY);
            assertError(() -> service.submit(AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.minusDays(1)),
                    UploadSettingErrorCode.UPLOAD_GRAIN_EFFECTIVE_DATE_TOO_EARLY);
        });
        assertThat(rows()).isZero();
        assertThat(audit.rows()).as("校验没过的不留痕").isEmpty();

        // 东八区的 23:59 提交，明天还是明天；过了零点，原来的“明天”就是今天了
        clock.set(Instant.parse("2026-12-01T15:59:00Z"));
        assertThat(submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TOMORROW).effectiveDate())
                .isEqualTo(TOMORROW);
        clock.set(Instant.parse("2026-12-01T16:00:00Z"));
        as(admin(E1), () -> assertError(
                () -> service.submit(AccessEnv.PROD, WX, UploadGrain.DAILY_SUMMARY, TOMORROW),
                UploadSettingErrorCode.UPLOAD_GRAIN_EFFECTIVE_DATE_TOO_EARLY));
    }

    @Test
    void 目标粒度和现在的一样不收_缺东西不收_没有这个来源系统不收() {
        as(admin(E1), () -> {
            assertError(() -> service.submit(AccessEnv.PROD, HQ, UploadGrain.LINE, TOMORROW),
                    UploadSettingErrorCode.UPLOAD_GRAIN_SAME_AS_CURRENT);
            assertError(() -> service.submit(null, HQ, UploadGrain.DAILY_SUMMARY, TOMORROW),
                    UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
            assertError(() -> service.submit(AccessEnv.PROD, " ", UploadGrain.DAILY_SUMMARY, TOMORROW),
                    UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
            assertError(() -> service.submit(AccessEnv.PROD, HQ, null, TOMORROW),
                    UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
            assertError(() -> service.submit(AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, null),
                    UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
            assertError(() -> service.submit(AccessEnv.PROD, "SRC-NONE", UploadGrain.DAILY_SUMMARY, TOMORROW),
                    UploadSettingErrorCode.UPLOAD_SETTING_SOURCE_NOT_FOUND);
            assertError(() -> service.overview(null), UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        });
        assertThat(rows()).isZero();
    }

    @Test
    void 一个来源系统同时只有一条待生效的() {
        UploadGrainSwitch first = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));
        maxPerMonth.set(5);
        as(admin(E1), () -> {
            assertError(() -> service.submit(AccessEnv.PROD, HQ, UploadGrain.LINE, TODAY.plusDays(20)),
                    UploadSettingErrorCode.UPLOAD_GRAIN_PENDING_EXISTS);
            assertError(() -> service.submit(AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(3)),
                    UploadSettingErrorCode.UPLOAD_GRAIN_PENDING_EXISTS);
        });
        assertThat(rows()).isEqualTo(1);
        // 到了生效业务日期、系统还没标成已生效的时候也提交不了；标成已生效以后就能提交下一条
        at(TODAY.plusDays(9), 0);
        as(admin(E1), () -> assertError(
                () -> service.submit(AccessEnv.PROD, HQ, UploadGrain.LINE, TODAY.plusDays(20)),
                UploadSettingErrorCode.UPLOAD_GRAIN_PENDING_EXISTS));
        assertThat(source(E1, AccessEnv.PROD, HQ).canSwitch()).isFalse();
        assertThat(activator.activateDue(10)).isEqualTo(1);
        UploadGrainSwitch second = submit(E1, AccessEnv.PROD, HQ, UploadGrain.LINE, TODAY.plusDays(20));
        assertThat(second.fromGrain()).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(stored(first.switchId()).status()).isEqualTo(UploadGrainSwitchStatus.ACTIVE);
    }

    // ------------------------------------------------------------------ 频率

    @Test
    void 同一个来源系统每月最多提交参数规定的次数_撤销不恢复次数_下个月重新算_别的来源系统各算各的() {
        UploadGrainSwitch first = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));
        as(admin(E1), () -> service.cancel(first.switchId()));

        SourceGrain hq = source(E1, AccessEnv.PROD, HQ);
        assertThat(hq.pendingSwitch()).isNull();
        assertThat(hq.switchesThisMonth()).isEqualTo(1);
        assertThat(hq.canSwitch()).as("撤销了，但本月的次数用掉了").isFalse();
        as(admin(E1), () -> assertError(
                () -> service.submit(AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9)),
                UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_LIMIT_REACHED));
        // 别的来源系统、别的环境、别的企业各算各的
        submit(E1, AccessEnv.PROD, WX, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));
        submit(E1, AccessEnv.SANDBOX, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));
        submit(E2, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));

        // 12 月 31 日 23:59 还是本月
        clock.set(Instant.parse("2026-12-31T15:59:00Z"));
        as(admin(E1), () -> assertError(
                () -> service.submit(AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, LocalDate.of(2027, 1, 5)),
                UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_LIMIT_REACHED));
        // 1 月 1 日 00:00 是下个月，次数重新算
        clock.set(Instant.parse("2026-12-31T16:00:00Z"));
        assertThat(source(E1, AccessEnv.PROD, HQ).switchesThisMonth()).isZero();
        assertThat(source(E1, AccessEnv.PROD, HQ).canSwitch()).isTrue();
        UploadGrainSwitch january = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY,
                LocalDate.of(2027, 1, 5));
        assertThat(january.status()).isEqualTo(UploadGrainSwitchStatus.PENDING);
        assertThat(source(E1, AccessEnv.PROD, HQ).switchesThisMonth()).isEqualTo(1);
    }

    @Test
    void 每月的次数从参数里读_参数调成两次就能提交两次_第三次不行() {
        maxPerMonth.set(2);
        assertThat(call(admin(E1), () -> service.overview(AccessEnv.PROD)).maxSwitchesPerMonth()).isEqualTo(2);
        UploadGrainSwitch first = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));
        assertThat(source(E1, AccessEnv.PROD, HQ).canSwitch()).as("有待生效的").isFalse();
        as(admin(E1), () -> service.cancel(first.switchId()));
        assertThat(source(E1, AccessEnv.PROD, HQ).canSwitch()).as("两次里用了一次").isTrue();
        UploadGrainSwitch second = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(5));
        as(admin(E1), () -> service.cancel(second.switchId()));
        assertThat(source(E1, AccessEnv.PROD, HQ).switchesThisMonth()).isEqualTo(2);
        as(admin(E1), () -> assertError(
                () -> service.submit(AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(5)),
                UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_LIMIT_REACHED));
        assertThat(rows()).isEqualTo(2);
    }

    @Test
    void 前面的检查过了以后别人又提交又撤销了一次_插入以后再数一遍_超了就整个回滚() {
        maxPerMonth.set(1);
        // 事务开始以前，另一个人提交了一条又撤销了：没有待生效的，但本月的次数用掉了
        beforeTx.set(() -> db.admin().update("INSERT INTO " + db.switchTable() + " (switch_id, enterprise_id, env, "
                + "source_system, from_grain, to_grain, effective_date, status, pending_marker, submitted_by, "
                + "submitted_at, cancelled_by, cancelled_at, updated_at) VALUES (9640101900, ?, 'PROD', ?, 'LINE', "
                + "'DAILY_SUMMARY', '2026-12-20', 'CANCELLED', NULL, 7, '2026-12-01 10:00:00', 7, "
                + "'2026-12-01 10:00:01', '2026-12-01 10:00:01')", E1, HQ));
        as(admin(E1), () -> assertError(
                () -> service.submit(AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9)),
                UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_LIMIT_REACHED));
        assertThat(rows()).as("只有别人那一条，自己插入的回滚了").isEqualTo(1);
        assertThat(audit.of(AuditAction.UPLOAD_SETTING_CHANGE)).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.FAILURE);
    }

    @Test
    void 十个人同时给同一个来源系统提交_只有一个成_库里只有一条待生效的() throws Exception {
        maxPerMonth.set(31);
        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Object>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                LocalDate effective = TODAY.plusDays(2 + i);
                Callable<Object> task = () -> {
                    go.await();
                    return catchThrowable(() -> submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, effective));
                };
                futures.add(pool.submit(task));
            }
            go.countDown();
            int succeeded = 0;
            for (Future<Object> future : futures) {
                Object outcome = future.get(60, TimeUnit.SECONDS);
                if (outcome == null) {
                    succeeded++;
                } else {
                    assertThat(outcome).isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode())
                            .isEqualTo(UploadSettingErrorCode.UPLOAD_GRAIN_PENDING_EXISTS));
                }
            }
            assertThat(succeeded).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(rows()).isEqualTo(1);
        assertThat(db.admin().queryForObject("SELECT COUNT(switch_id) FROM " + db.switchTable()
                + " WHERE status = 'PENDING' AND pending_marker = 1", Long.class)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ 撤销

    @Test
    void 生效前撤销_变成已取消_来源系统继续用原来的粒度_留痕_不发通知() {
        UploadGrainSwitch pending = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));
        audit.clear();
        clock.advance(Duration.ofHours(3));

        UploadGrainSwitch cancelled = call(admin(E1), () -> service.cancel(pending.switchId()));

        assertThat(cancelled.status()).isEqualTo(UploadGrainSwitchStatus.CANCELLED);
        assertThat(cancelled.cancelledBy()).isEqualTo(admin(E1).userId());
        assertThat(cancelled.cancelledByName()).isEqualTo("下游成员");
        assertThat(cancelled.cancelledAt()).isEqualTo(LocalDateTime.of(2026, 12, 1, 13, 0));
        assertThat(cancelled.activatedAt()).isNull();
        assertThat(stored(pending.switchId())).isEqualTo(cancelled);
        assertThat(db.admin().queryForObject("SELECT pending_marker FROM " + db.switchTable()
                + " WHERE switch_id = ?", Integer.class, pending.switchId())).isNull();
        assertThat(reader.grainAt(E1, AccessEnv.PROD, HQ, TODAY.plusDays(9))).isEqualTo(UploadGrain.LINE);
        assertThat(reader.grainAt(E1, AccessEnv.PROD, HQ, TODAY.plusDays(30))).isEqualTo(UploadGrain.LINE);
        assertThat(source(E1, AccessEnv.PROD, HQ).pendingSwitch()).isNull();

        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.UPLOAD_SETTING_CHANGE);
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(rows.get(0).event().summary()).isEqualTo("撤销待生效的上传粒度切换");
        assertThat(rows.get(0).event().objectId()).isEqualTo(String.valueOf(pending.switchId()));
        assertThat(captured.last().before()).containsEntry("状态", "PENDING");
        assertThat(captured.last().after()).containsEntry("状态", "CANCELLED").containsEntry("新粒度", "DAILY_SUMMARY");

        // 到了原定的生效业务日期，取消了的不会被标成已生效，也不发通知
        at(TODAY.plusDays(9), 8);
        assertThat(activator.activateDue(10)).isZero();
        assertThat(stored(pending.switchId()).status()).isEqualTo(UploadGrainSwitchStatus.CANCELLED);
        assertThat(notify.published()).isEmpty();
    }

    @Test
    void 不允许的转换_已取消的不能再撤销_已生效的不能撤销_都报3942_库里不变() {
        UploadGrainSwitch cancelled = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));
        as(admin(E1), () -> service.cancel(cancelled.switchId()));
        UploadGrainSwitch active = submit(E1, AccessEnv.PROD, WX, UploadGrain.DAILY_SUMMARY, TOMORROW);
        at(TOMORROW, 1);
        assertThat(activator.activateDue(10)).isEqualTo(1);
        UploadGrainSwitch cancelledRow = stored(cancelled.switchId());
        UploadGrainSwitch activeRow = stored(active.switchId());
        audit.clear();

        as(admin(E1), () -> {
            assertError(() -> service.cancel(cancelled.switchId()),
                    UploadSettingErrorCode.UPLOAD_GRAIN_TRANSITION_NOT_ALLOWED);
            assertError(() -> service.cancel(active.switchId()),
                    UploadSettingErrorCode.UPLOAD_GRAIN_TRANSITION_NOT_ALLOWED);
            assertError(() -> service.cancel(9_640_101_999L), UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_NOT_FOUND);
        });
        // 系统任务拿着已取消、已生效的去标成已生效，同样报 3942
        AuditActors.runAs(AuditActor.systemOnBehalfOf(E1, UploadGrainActivator.TASK), () -> {
            assertError(() -> activator.activate(cancelledRow),
                    UploadSettingErrorCode.UPLOAD_GRAIN_TRANSITION_NOT_ALLOWED);
            assertError(() -> activator.activate(activeRow),
                    UploadSettingErrorCode.UPLOAD_GRAIN_TRANSITION_NOT_ALLOWED);
        });
        assertThat(stored(cancelled.switchId())).isEqualTo(cancelledRow);
        assertThat(stored(active.switchId())).isEqualTo(activeRow);
        assertThat(audit.rows()).as("状态机不放行的不留痕").isEmpty();
        assertThat(notify.of(NotifyEvent.DN_GRAIN_SWITCH_EFFECTIVE)).hasSize(1);
    }

    @Test
    void 到了生效业务日期就不能撤销了_哪怕系统还没把它标成已生效() {
        UploadGrainSwitch pending = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TOMORROW);
        // 前一天 23:59 还能撤销的条件成立；零点一过就不行
        clock.set(Instant.parse("2026-12-01T15:59:59Z"));
        assertThat(source(E1, AccessEnv.PROD, HQ).pendingSwitch()).isNotNull();
        clock.set(Instant.parse("2026-12-01T16:00:00Z"));
        assertThat(stored(pending.switchId()).status()).isEqualTo(UploadGrainSwitchStatus.PENDING);
        as(admin(E1), () -> assertError(() -> service.cancel(pending.switchId()),
                UploadSettingErrorCode.UPLOAD_GRAIN_CANCEL_TOO_LATE));
        assertThat(stored(pending.switchId()).status()).isEqualTo(UploadGrainSwitchStatus.PENDING);
        SourceGrain hq = source(E1, AccessEnv.PROD, HQ);
        assertThat(hq.grain()).as("已经在起作用").isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(hq.grainEffectiveFrom()).isEqualTo(TOMORROW);
        assertThat(hq.pendingSwitch()).as("已经起作用的不再当成待生效的给页面").isNull();
        assertThat(hq.canSwitch()).isFalse();
    }

    @Test
    void 撤销的时候被别的操作抢先改了_带条件的更新改不成_报3943_留痕记成失败() {
        UploadGrainSwitch pending = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));
        audit.clear();
        // 读到的还是待生效；更新以前，另一个人已经把它撤销了
        beforeTx.set(() -> db.admin().update("UPDATE " + db.switchTable() + " SET status = 'CANCELLED', "
                + "pending_marker = NULL, cancelled_by = 7, cancelled_at = '2026-12-01 10:00:01' "
                + "WHERE switch_id = ?", pending.switchId()));
        as(admin(E1), () -> assertError(() -> service.cancel(pending.switchId()),
                UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_CONFLICT));
        assertThat(stored(pending.switchId()).cancelledBy()).as("留下的是先到的那一次").isEqualTo(7L);
        assertThat(audit.of(AuditAction.UPLOAD_SETTING_CHANGE)).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.FAILURE);
    }

    @Test
    void 存取层的带条件更新_不是待生效的改不动_日期不对的改不动_别家企业的改不动() {
        UploadGrainSwitch pending = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));
        LocalDateTime now = LocalDateTime.of(2026, 12, 1, 11, 0);
        long id = pending.switchId();

        assertThat(store.activate(id, TODAY.plusDays(8), now)).as("还没到生效业务日期，标不成已生效").isFalse();
        assertThat(store.cancel(E2, id, TODAY, 1L, "别家", now)).as("别家企业撤销不了").isFalse();
        assertThat(store.cancel(E1, id, TODAY.plusDays(9), 1L, "晚了", now)).as("到了生效业务日期，撤销不了").isFalse();
        assertThat(stored(id)).isEqualTo(pending);

        assertThat(store.cancel(E1, id, TODAY.plusDays(8), 1L, "管理员", now)).isTrue();
        assertThat(store.cancel(E1, id, TODAY.plusDays(8), 1L, "管理员", now)).as("已取消的不能再撤销").isFalse();
        assertThat(store.activate(id, TODAY.plusDays(9), now)).as("已取消的标不成已生效").isFalse();
        assertThat(stored(id).status()).isEqualTo(UploadGrainSwitchStatus.CANCELLED);

        UploadGrainSwitch other = submit(E1, AccessEnv.PROD, WX, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));
        assertThat(store.activate(other.switchId(), TODAY.plusDays(9), now)).isTrue();
        assertThat(store.activate(other.switchId(), TODAY.plusDays(9), now)).as("已生效的不能再标一次").isFalse();
        assertThat(store.cancel(E1, other.switchId(), TODAY, 1L, "管理员", now)).as("已生效的撤销不了").isFalse();
        assertThat(stored(other.switchId()).status()).isEqualTo(UploadGrainSwitchStatus.ACTIVE);
    }

    // ------------------------------------------------------------------ 到生效业务日期

    @Test
    void 到生效业务日期_系统把它标成已生效_发一条粒度切换已生效的通知_留痕记在系统任务名下_再跑不重复() {
        UploadGrainSwitch pending = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));
        audit.clear();

        // 生效业务日期的前一天 23:59：还不到
        clock.set(Instant.parse("2026-12-09T15:59:00Z"));
        assertThat(activator.activateDue(10)).isZero();
        assertThat(stored(pending.switchId()).status()).isEqualTo(UploadGrainSwitchStatus.PENDING);
        assertThat(notify.published()).isEmpty();
        assertThat(audit.rows()).isEmpty();

        // 生效业务日期的 00:05
        clock.set(Instant.parse("2026-12-09T16:05:00Z"));
        assertThat(activator.activateDue(10)).isEqualTo(1);
        UploadGrainSwitch active = stored(pending.switchId());
        assertThat(active.status()).isEqualTo(UploadGrainSwitchStatus.ACTIVE);
        assertThat(active.activatedAt()).isEqualTo(LocalDateTime.of(2026, 12, 10, 0, 5));
        assertThat(active.cancelledAt()).isNull();
        assertThat(db.admin().queryForObject("SELECT pending_marker FROM " + db.switchTable()
                + " WHERE switch_id = ?", Integer.class, pending.switchId())).isNull();

        List<NotificationRequest> sent = notify.published();
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).event()).isEqualTo(NotifyEvent.DN_GRAIN_SWITCH_EFFECTIVE);
        assertThat(sent.get(0).enterpriseId()).isEqualTo(E1);
        assertThat(sent.get(0).variables()).isEqualTo(Map.of("effectiveDate", "2026-12-10"));
        assertThat(sent.get(0).dedupKey()).isEqualTo("grain-switch-" + pending.switchId());
        assertThat(sent.get(0).occurredOn()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(sent.get(0).recipientUserIds()).as("按角色找接收人：企业管理员、接口对接员").isEmpty();
        assertThat(NotifyEvent.DN_GRAIN_SWITCH_EFFECTIVE.roles())
                .containsExactlyInAnyOrder(Role.DN_ADMIN, Role.DN_INTEGRATOR);

        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.UPLOAD_SETTING_CHANGE);
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(rows.get(0).actor().type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(rows.get(0).actor().name()).isEqualTo("upload-grain-activate");
        assertThat(rows.get(0).actor().enterpriseId()).isEqualTo(E1);
        assertThat(rows.get(0).event().targetEnterpriseId()).isEqualTo(E1);
        assertThat(rows.get(0).event().summary()).isEqualTo("上传粒度切换到生效业务日期，已生效");
        assertThat(captured.last().before()).containsEntry("状态", "PENDING");
        assertThat(captured.last().after()).containsEntry("状态", "ACTIVE");

        SourceGrain hq = source(E1, AccessEnv.PROD, HQ);
        assertThat(hq.grain()).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(hq.grainEffectiveFrom()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(hq.pendingSwitch()).isNull();

        // 再跑一遍没有可做的，通知不多发
        assertThat(activator.activateDue(10)).isZero();
        assertThat(notify.published()).hasSize(1);
    }

    @Test
    void 沙箱环境的切换到期一样生效一样留痕_但不发通知_一次只处理limit条() {
        submit(E1, AccessEnv.SANDBOX, HQ, UploadGrain.DAILY_SUMMARY, TOMORROW);
        submit(E1, AccessEnv.PROD, WX, UploadGrain.DAILY_SUMMARY, TOMORROW.plusDays(1));
        submit(E2, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TOMORROW.plusDays(2));
        audit.clear();
        at(TOMORROW.plusDays(5), 9);

        // 先到期的先处理
        assertThat(activator.activateDue(1)).isEqualTo(1);
        assertThat(reader.timeline(E1, AccessEnv.SANDBOX, HQ).pending()).isEmpty();
        assertThat(reader.timeline(E1, AccessEnv.PROD, WX).pending()).isPresent();
        assertThat(notify.published()).as("沙箱的不发通知").isEmpty();
        assertThat(audit.of(AuditAction.UPLOAD_SETTING_CHANGE)).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);

        assertThat(activator.activateDue(10)).isEqualTo(2);
        assertThat(notify.of(NotifyEvent.DN_GRAIN_SWITCH_EFFECTIVE)).extracting(NotificationRequest::enterpriseId)
                .containsExactly(E1, E2);
        assertThat(db.admin().queryForObject("SELECT COUNT(switch_id) FROM " + db.switchTable()
                + " WHERE status = 'ACTIVE'", Long.class)).isEqualTo(3);
    }

    @Test
    void 到期生效和撤销撞上_任务拿着撤销以前读到的去改_改不成_不发通知() {
        UploadGrainSwitch pending = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));
        UploadGrainSwitch stale = stored(pending.switchId());
        as(admin(E1), () -> service.cancel(pending.switchId()));
        at(TODAY.plusDays(9), 0);
        audit.clear();

        AuditActors.runAs(AuditActor.systemOnBehalfOf(E1, UploadGrainActivator.TASK),
                () -> assertError(() -> activator.activate(stale),
                        UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_CONFLICT));
        assertThat(stored(pending.switchId()).status()).isEqualTo(UploadGrainSwitchStatus.CANCELLED);
        assertThat(notify.published()).isEmpty();
        assertThat(audit.of(AuditAction.UPLOAD_SETTING_CHANGE)).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.FAILURE);
    }

    @Test
    void 还没到生效业务日期_任务硬要标成已生效_带条件的更新改不成() {
        UploadGrainSwitch pending = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));
        AuditActors.runAs(AuditActor.systemOnBehalfOf(E1, UploadGrainActivator.TASK),
                () -> assertError(() -> activator.activate(pending),
                        UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_CONFLICT));
        assertThat(stored(pending.switchId()).status()).isEqualTo(UploadGrainSwitchStatus.PENDING);
        assertThat(notify.published()).isEmpty();
    }

    // ------------------------------------------------------------------ 切换日前后的粒度

    @Test
    void 给网关和上传任务的只读入口_切换日前一天是原粒度_当天和后一天是新粒度_不等任务跑() {
        LocalDate effective = TODAY.plusDays(9);
        assertThat(reader.grainAt(E1, AccessEnv.PROD, HQ, effective)).as("没有切换过").isEqualTo(UploadGrain.LINE);
        submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, effective);

        // 刚提交、还是待生效的时候，按业务日期已经分得清
        assertThat(reader.grainAt(E1, AccessEnv.PROD, HQ, effective.minusDays(1))).isEqualTo(UploadGrain.LINE);
        assertThat(reader.grainAt(E1, AccessEnv.PROD, HQ, effective)).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(reader.grainAt(E1, AccessEnv.PROD, HQ, effective.plusDays(1))).isEqualTo(UploadGrain.DAILY_SUMMARY);

        // 到了那一天、任务还没跑：一样
        at(effective, 0);
        assertThat(reader.timeline(E1, AccessEnv.PROD, HQ).pending()).isPresent();
        assertThat(reader.grainAt(E1, AccessEnv.PROD, HQ, effective.minusDays(1))).isEqualTo(UploadGrain.LINE);
        assertThat(reader.grainAt(E1, AccessEnv.PROD, HQ, effective)).isEqualTo(UploadGrain.DAILY_SUMMARY);

        // 任务跑过以后：一样；补传切换日以前的业务日期仍然是原粒度
        assertThat(activator.activateDue(10)).isEqualTo(1);
        UploadGrainTimeline timeline = reader.timeline(E1, AccessEnv.PROD, HQ);
        assertThat(timeline.grainAt(effective.minusDays(1))).isEqualTo(UploadGrain.LINE);
        assertThat(timeline.grainAt(effective)).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(timeline.grainAt(effective.plusDays(1))).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(timeline.grainAt(LocalDate.of(2026, 10, 1))).isEqualTo(UploadGrain.LINE);
        // 别的来源系统不受影响
        assertThat(reader.grainAt(E1, AccessEnv.PROD, WX, effective)).isEqualTo(UploadGrain.LINE);
        assertError(() -> reader.grainAt(E1, AccessEnv.PROD, HQ, null),
                UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        assertError(() -> reader.timeline(E1, null, HQ), UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
    }

    @Test
    void 切过去下个月又切回来_两个切换日前后各自对得上_原粒度记的是当时的() {
        LocalDate first = LocalDate.of(2026, 12, 10);
        LocalDate second = LocalDate.of(2027, 1, 15);
        submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, first);
        at(first, 1);
        activator.activateDue(10);
        at(LocalDate.of(2027, 1, 4), 10);
        UploadGrainSwitch back = submit(E1, AccessEnv.PROD, HQ, UploadGrain.LINE, second);
        assertThat(back.fromGrain()).isEqualTo(UploadGrain.DAILY_SUMMARY);
        as(admin(E1), () -> assertError(
                () -> service.submit(AccessEnv.PROD, WX, UploadGrain.LINE, second),
                UploadSettingErrorCode.UPLOAD_GRAIN_SAME_AS_CURRENT));

        UploadGrainTimeline timeline = reader.timeline(E1, AccessEnv.PROD, HQ);
        assertThat(timeline.grainAt(first.minusDays(1))).isEqualTo(UploadGrain.LINE);
        assertThat(timeline.grainAt(first)).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(timeline.grainAt(second.minusDays(1))).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(timeline.grainAt(second)).isEqualTo(UploadGrain.LINE);
        assertThat(timeline.grainAt(second.plusDays(1))).isEqualTo(UploadGrain.LINE);

        SourceGrain hq = source(E1, AccessEnv.PROD, HQ);
        assertThat(hq.grain()).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(hq.grainEffectiveFrom()).isEqualTo(first);
        assertThat(hq.pendingSwitch().toGrain()).isEqualTo(UploadGrain.LINE);
    }

    // ------------------------------------------------------------------ 切换记录

    @Test
    void 切换记录_新提交的在前_键集翻页不重不漏_可以只看一个来源系统_游标不对报格式错误() {
        maxPerMonth.set(31);
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            String source = i % 2 == 0 ? HQ : WX;
            UploadGrainSwitch each = submit(E1, AccessEnv.PROD, source, UploadGrain.DAILY_SUMMARY,
                    TODAY.plusDays(3 + i));
            ids.add(0, each.switchId());
            as(admin(E1), () -> service.cancel(each.switchId()));
            clock.advance(Duration.ofMinutes(1));
        }
        submit(E1, AccessEnv.SANDBOX, HQ, UploadGrain.DAILY_SUMMARY, TOMORROW);
        submit(E2, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TOMORROW);

        List<Long> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            String current = cursor;
            KeysetPage<UploadGrainSwitch> page = call(admin(E1),
                    () -> service.page(AccessEnv.PROD, null, current, 2));
            page.items().forEach(each -> seen.add(each.switchId()));
            cursor = page.nextCursor();
            pages++;
        } while (cursor != null);
        assertThat(pages).isEqualTo(3);
        assertThat(seen).as("只有本企业正式环境的五条，新提交的在前").containsExactlyElementsOf(ids);

        KeysetPage<UploadGrainSwitch> wx = call(admin(E1), () -> service.page(AccessEnv.PROD, WX, null, 20));
        assertThat(wx.items()).extracting(UploadGrainSwitch::sourceSystem).containsExactly(WX, WX);
        assertThat(wx.nextCursor()).isNull();
        KeysetPage<UploadGrainSwitch> hqFirst = call(admin(E1), () -> service.page(AccessEnv.PROD, HQ, null, 2));
        assertThat(hqFirst.items()).hasSize(2);
        KeysetPage<UploadGrainSwitch> hqRest = call(admin(E1),
                () -> service.page(AccessEnv.PROD, HQ, hqFirst.nextCursor(), 2));
        assertThat(hqRest.items()).hasSize(1);
        assertThat(hqRest.nextCursor()).isNull();
        assertThat(call(admin(E1), () -> service.page(AccessEnv.SANDBOX, null, null, 20)).items()).hasSize(1);

        as(admin(E1), () -> {
            assertError(() -> service.page(AccessEnv.PROD, null, "不是游标", 20), CommonErrorCode.INVALID_FIELD_FORMAT);
            assertError(() -> service.page(AccessEnv.PROD, null, null, 0),
                    UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
            assertError(() -> service.page(AccessEnv.PROD, null, null, 101),
                    UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
            assertError(() -> service.page(null, null, null, 20),
                    UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        });
    }

    // ------------------------------------------------------------------ 留痕写不进去

    @Test
    void 留痕写不进去_什么都不改() {
        UploadGrainSwitch pending = submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TOMORROW);
        audit.failWrites(true);
        as(admin(E1), () -> {
            assertThat(catchThrowable(() -> service.cancel(pending.switchId()))).isInstanceOf(BizException.class);
            assertThat(catchThrowable(() -> service.submit(AccessEnv.PROD, WX, UploadGrain.DAILY_SUMMARY, TOMORROW)))
                    .isInstanceOf(BizException.class);
        });
        at(TOMORROW, 1);
        assertThat(activator.activateDue(10)).as("留不了痕就不标成已生效，下一轮再试").isZero();
        audit.failWrites(false);
        assertThat(rows()).isEqualTo(1);
        assertThat(stored(pending.switchId())).isEqualTo(pending);
        assertThat(notify.published()).isEmpty();

        assertThat(activator.activateDue(10)).isEqualTo(1);
        assertThat(notify.published()).hasSize(1);
    }

    // ------------------------------------------------------------------ 给 ERP 的上传设置查询

    @Test
    void 上传设置查询_不看登录态_返回现在的粒度_生效业务日期_没生效的切换_价格上传没有开启() {
        Snapshot fresh = settings.query(E1, AccessEnv.PROD, HQ);
        assertThat(fresh.sourceSystem()).isEqualTo(HQ);
        assertThat(fresh.grain()).isEqualTo(UploadGrain.LINE);
        assertThat(fresh.grainEffectiveFrom()).isEqualTo(LocalDate.of(2026, 9, 21));
        assertThat(fresh.pendingSwitch()).isNull();
        assertThat(fresh.priceUpload()).isEqualTo(UploadSettingPrice.OFF);
        assertThat(fresh.priceUpload().enabled()).isFalse();
        assertThat(fresh.priceUpload().scope()).isNull();
        assertThat(fresh.priceUpload().defaults()).isNull();

        submit(E1, AccessEnv.PROD, HQ, UploadGrain.DAILY_SUMMARY, TODAY.plusDays(9));
        Snapshot waiting = settings.query(E1, AccessEnv.PROD, HQ);
        assertThat(waiting.grain()).isEqualTo(UploadGrain.LINE);
        assertThat(waiting.pendingSwitch().toGrain()).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(waiting.pendingSwitch().effectiveDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        // 别的来源系统、别的环境、别的企业看不到这条
        assertThat(settings.query(E1, AccessEnv.PROD, WX).pendingSwitch()).isNull();
        assertThat(settings.query(E1, AccessEnv.SANDBOX, HQ).pendingSwitch()).isNull();
        assertThat(settings.query(E2, AccessEnv.PROD, HQ).pendingSwitch()).isNull();

        // 到了生效业务日期，任务还没跑：已经是新粒度，没有“没生效的切换”了
        at(TODAY.plusDays(9), 0);
        Snapshot effective = settings.query(E1, AccessEnv.PROD, HQ);
        assertThat(effective.grain()).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(effective.grainEffectiveFrom()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(effective.pendingSwitch()).isNull();

        assertError(() -> settings.query(E1, AccessEnv.PROD, "SRC-E2"),
                UploadSettingErrorCode.UPLOAD_SETTING_SOURCE_NOT_FOUND);
        assertError(() -> settings.query(E1, AccessEnv.SANDBOX, WX),
                UploadSettingErrorCode.UPLOAD_SETTING_SOURCE_NOT_FOUND);
        assertError(() -> settings.query(E1, null, HQ), UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        assertError(() -> settings.query(E1, AccessEnv.PROD, " "),
                UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        assertThat(audit.of(AuditAction.DATA_QUERY)).as("只读，不留痕").isEmpty();
    }

    @Test
    void 上传设置查询_价格上传的部分由别的任务提供_给什么返回什么_没给按没有开启() {
        UploadSettingPrice on = new UploadSettingPrice(true,
                new UploadSettingPrice.Scope(List.of("建材"), List.of(), List.of("某钢"), List.of()),
                new UploadSettingPrice.Defaults(true, "EXW", "THEORETICAL"));
        price.set(on);
        assertThat(settings.query(E1, AccessEnv.PROD, HQ).priceUpload()).isEqualTo(on);
        price.set(null);
        assertThat(settings.query(E1, AccessEnv.PROD, HQ).priceUpload()).isEqualTo(UploadSettingPrice.OFF);
    }
}
