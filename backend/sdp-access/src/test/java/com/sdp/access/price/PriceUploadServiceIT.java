package com.sdp.access.price;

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
import com.sdp.access.price.PriceUploadService.CloseResult;
import com.sdp.access.price.PriceUploadService.PurgeResult;
import com.sdp.access.price.PriceUploadService.View;
import com.sdp.access.price.persistence.biz.JdbcPricePurgeStore;
import com.sdp.access.price.persistence.biz.JdbcPriceUploadStore;
import com.sdp.access.setting.UploadSettingPrice;
import com.sdp.common.audit.AuditAction;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 价格上传的全部规则在真的 TiDB 上：默认关闭、开启要确认条款、披露用途、范围、口径默认值、关闭、清除、
 * 变更记录、权限、并发、留痕、通知，以及“上传设置查询”里价格那一块读到的内容。
 * 表是照迁移脚本建的临时表（it_prc_svc_ 开头），读写用业务后台服务的真实账号；审计、通知、清除消息的出口是内存里的替身。
 * 企业标识在 9660000 到 9664999 里。
 */
@SdpIntegrationTest
@Timeout(value = 3, unit = TimeUnit.MINUTES)
class PriceUploadServiceIT {

    /** 东八区 2026-12-01 10:00。 */
    private static final Instant START = Instant.parse("2026-12-01T02:00:00Z");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 10, 0);
    private static final LocalDate TODAY = NOW.toLocalDate();
    private static final long E1 = 9_660_101L;
    private static final long E2 = 9_660_102L;
    private static final long NON_STEEL = 9_660_103L;
    private static final PriceUploadStatus ON_SHARE = PriceUploadStatus.ON_SHARE;
    private static final PriceUploadStatus ON_SELF = PriceUploadStatus.ON_SELF;
    private static final PriceUploadStatus OFF = PriceUploadStatus.OFF;
    private static final PriceScope PIPES_WH01 = new PriceScope(List.of("PIPE"), List.of(), List.of("730001"),
            List.of("WH01"));
    private static final PriceDefaults DELIVERED_SCALE = new PriceDefaults(false, PriceDefaults.Term.DELIVERED,
            PriceDefaults.WeightMode.SCALE);

    private static PriceItDb db;

    private final TestClock clock = new TestClock(START);
    private final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    private final CapturingAudit captured = new CapturingAudit(audit);
    private final InMemoryNotificationPublisher notifications = new InMemoryNotificationPublisher();
    private final AtomicReference<Runnable> beforeTx = new AtomicReference<>();
    private final Set<String> unknownCategories = new HashSet<>();
    private final Set<String> unknownMills = new HashSet<>();
    private final List<PricePurgeMessage> sent = new ArrayList<>();
    /** 清除消息的出口现在的样子：true 接上了，false 没接上。 */
    private final AtomicBoolean connected = new AtomicBoolean(true);
    private final AtomicBoolean publishFails = new AtomicBoolean();

    private JdbcPriceUploadStore store;
    private JdbcPricePurgeStore purges;
    private PriceUploadService service;
    /** 正式运行的样子：“仅自查与对标”没有开放。 */
    private PriceUploadService production;
    private PricePurgeDispatcher dispatcher;

    @BeforeAll
    static void createTables() {
        db = PriceItDb.create("it_prc_svc_");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        store = db.uploadStore();
        purges = db.purgeStore();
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
        PriceUploadEligibility eligibility = enterpriseId -> enterpriseId != NON_STEEL;
        PriceScopeCatalog catalog = (dimension, values) -> {
            Set<String> unknown = new HashSet<>(values);
            unknown.retainAll(dimension == PriceScopeCatalog.Dimension.CATEGORY ? unknownCategories : unknownMills);
            return unknown;
        };
        PricePurgePublisher publisher = message -> {
            if (publishFails.get()) {
                throw new IllegalStateException("消息队列连不上");
            }
            if (!connected.get()) {
                return false;
            }
            sent.add(message);
            return true;
        };
        dispatcher = new PricePurgeDispatcher(purges, publisher, clock);
        TestIds ids = new TestIds();
        service = new PriceUploadService(store, purges, eligibility, catalog, dispatcher, notifications, tx, captured,
                ids, clock, true);
        production = new PriceUploadService(store, purges, eligibility, catalog, dispatcher, notifications, tx,
                captured, ids, clock, false);
    }

    // ------------------------------------------------------------------ 小工具

    private View open(long enterpriseId, PriceUploadStatus usage) {
        View view = call(admin(enterpriseId), () -> service.open(true, usage, null, null));
        clock.advance(Duration.ofMinutes(1));
        return view;
    }

    private View view(long enterpriseId) {
        return call(admin(enterpriseId), () -> service.view());
    }

    private PriceUploadSetting stored(long enterpriseId) {
        return store.find(enterpriseId).orElseThrow();
    }

    private List<PriceUploadChange> changes(long enterpriseId) {
        return call(admin(enterpriseId), () -> service.changes(null, 100)).items();
    }

    private long count(String table) {
        return db.admin().queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }

    private long rows() {
        return count(db.settingTable()) + count(db.changeTable()) + count(db.purgeTable());
    }

    private List<String> notifiedItems() {
        return notifications.of(NotifyEvent.DN_PRICE_SETTING_CHANGED).stream()
                .map(request -> request.variables().get("item")).toList();
    }

    // ------------------------------------------------------------------ 默认关闭、看设置

    @Test
    void 默认关闭_没有设置过的企业看到的是关闭_范围不限_默认口径_库里没有行() {
        View view = view(E1);

        assertThat(view.setting().status()).isEqualTo(OFF);
        assertThat(view.setting().scope()).isEqualTo(PriceScope.UNRESTRICTED);
        assertThat(view.setting().defaults()).isEqualTo(new PriceDefaults(true, PriceDefaults.Term.EX_WAREHOUSE,
                PriceDefaults.WeightMode.THEORETICAL));
        assertThat(view.setting().stored()).isFalse();
        assertThat(view.setting().openedAt()).isNull();
        assertThat(view.applicable()).isTrue();
        assertThat(view.canOperate()).isTrue();
        assertThat(rows()).isZero();
        assertThat(audit.rows()).as("看不留痕").isEmpty();
        assertThat(new PriceUploadReader(store).enabled(E1)).isFalse();
    }

    @Test
    void 仅自查与对标能不能选_照服务的配置_正式运行不能选() {
        assertThat(view(E1).selfUsageAvailable()).isTrue();
        assertThat(call(admin(E1), () -> production.view()).selfUsageAvailable()).isFalse();
    }

    // ------------------------------------------------------------------ 开启

    @Test
    void 开启_参与披露_记下条款确认时间和操作人_变更记录_留痕_通知各一条() {
        View view = call(admin(E1), () -> service.open(true, ON_SHARE, null, null));

        PriceUploadSetting setting = stored(E1);
        assertThat(view.setting()).isEqualTo(setting);
        assertThat(setting.status()).isEqualTo(ON_SHARE);
        assertThat(setting.termsConfirmedAt()).isEqualTo(NOW);
        assertThat(setting.openedAt()).isEqualTo(NOW);
        assertThat(setting.openedBy()).isEqualTo(admin(E1).userId());
        assertThat(setting.openedByName()).isEqualTo("下游成员");
        assertThat(setting.closedAt()).isNull();
        assertThat(setting.version()).isEqualTo(1L);
        assertThat(setting.scope()).isEqualTo(PriceScope.UNRESTRICTED);
        assertThat(setting.defaults()).isEqualTo(PriceDefaults.INITIAL);

        List<PriceUploadChange> changes = changes(E1);
        assertThat(changes).hasSize(1);
        assertThat(changes.get(0).type()).isEqualTo(PriceUploadChange.Type.SWITCH);
        assertThat(changes.get(0).summary()).isEqualTo("开启价格上传（参与对上游的聚合披露）");
        assertThat(changes.get(0).detail()).isNull();
        assertThat(changes.get(0).changedBy()).isEqualTo(admin(E1).userId());
        assertThat(changes.get(0).createdAt()).isEqualTo(NOW);

        assertThat(audit.of(AuditAction.UPLOAD_SETTING_CHANGE)).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(audit.rows().get(0).event().objectType()).isEqualTo(PriceUploadService.OBJECT_SETTING);
        assertThat(audit.rows().get(0).event().objectId()).isEqualTo(String.valueOf(E1));
        assertThat(captured.last().before()).containsEntry("状态", "关闭");
        assertThat(captured.last().after()).containsEntry("状态", "开启·参与披露").containsEntry("范围·大类", "不限")
                .containsEntry("口径", "含税、仓库自提价、理计");

        List<NotificationRequest> notified = notifications.of(NotifyEvent.DN_PRICE_SETTING_CHANGED);
        assertThat(notified).hasSize(1);
        assertThat(notified.get(0).enterpriseId()).isEqualTo(E1);
        assertThat(notified.get(0).variables()).containsEntry("item", "开关");
        assertThat(notified.get(0).dedupKey()).isEqualTo("price-upload-" + changes.get(0).changeId());
        assertThat(new PriceUploadReader(store).enabled(E1)).isTrue();
    }

    @Test
    void 开启时没有确认条款_报3972_什么都没有变() {
        as(admin(E1), () -> assertError(() -> service.open(false, ON_SHARE, null, null),
                PriceUploadErrorCode.PRICE_UPLOAD_TERMS_NOT_CONFIRMED));

        assertThat(rows()).isZero();
        assertThat(notifications.published()).isEmpty();
        assertThat(view(E1).setting().status()).isEqualTo(OFF);
    }

    @Test
    void 开启时没有写明用途或者写成关闭_报3977() {
        as(admin(E1), () -> {
            assertError(() -> service.open(true, null, null, null), PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
            assertError(() -> service.open(true, OFF, null, null), PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
        });
        assertThat(rows()).isZero();
    }

    @Test
    void 开启时同时给了范围和口径() {
        View view = call(admin(E1), () -> service.open(true, ON_SHARE,
                new PriceScope(List.of("PIPE"), List.of(), List.of(" 730001 ", "730001"), List.of("WH01")),
                DELIVERED_SCALE));

        assertThat(view.setting().scope()).isEqualTo(PIPES_WH01);
        assertThat(stored(E1).scope()).isEqualTo(PIPES_WH01);
        assertThat(stored(E1).defaults()).isEqualTo(DELIVERED_SCALE);
        assertThat(captured.last().after()).containsEntry("范围·大类", "PIPE").containsEntry("范围·品牌", "730001")
                .containsEntry("范围·仓库", "WH01").containsEntry("范围·品名", "不限")
                .containsEntry("口径", "不含税、送到价、磅计");
    }

    @Test
    void 已经开启的再开启_报3970() {
        open(E1, ON_SHARE);
        long before = rows();

        as(admin(E1), () -> {
            assertError(() -> service.open(true, ON_SHARE, null, null),
                    PriceUploadErrorCode.PRICE_UPLOAD_TRANSITION_NOT_ALLOWED);
            assertError(() -> service.open(true, ON_SELF, null, null),
                    PriceUploadErrorCode.PRICE_UPLOAD_TRANSITION_NOT_ALLOWED);
        });
        assertThat(rows()).isEqualTo(before);
        assertThat(stored(E1).version()).isEqualTo(1L);
    }

    @Test
    void 开启并选择仅自查与对标_开放了才行_没开放报3973() {
        as(admin(E1), () -> assertError(() -> production.open(true, ON_SELF, null, null),
                PriceUploadErrorCode.PRICE_UPLOAD_USAGE_NOT_AVAILABLE));
        assertThat(rows()).isZero();

        View view = open(E1, ON_SELF);

        assertThat(view.setting().status()).isEqualTo(ON_SELF);
        assertThat(changes(E1).get(0).summary()).isEqualTo("开启价格上传（仅用于本企业自查与行业对标）");
        assertThat(captured.last().after()).containsEntry("状态", "开启·仅自查与对标");
    }

    // ------------------------------------------------------------------ 变更披露用途

    @Test
    void 变更披露用途_两种开启之间来回_各记一条_通知的是用途() {
        open(E1, ON_SHARE);
        notifications.clear();

        View toSelf = call(admin(E1), () -> service.changeUsage(ON_SELF));
        clock.advance(Duration.ofMinutes(1));
        View toShare = call(admin(E1), () -> service.changeUsage(ON_SHARE));

        assertThat(toSelf.setting().status()).isEqualTo(ON_SELF);
        assertThat(toShare.setting().status()).isEqualTo(ON_SHARE);
        assertThat(stored(E1).version()).isEqualTo(3L);
        assertThat(stored(E1).openedAt()).as("开启时间不动").isEqualTo(NOW);
        assertThat(changes(E1)).extracting(PriceUploadChange::type).containsExactly(PriceUploadChange.Type.USAGE,
                PriceUploadChange.Type.USAGE, PriceUploadChange.Type.SWITCH);
        assertThat(changes(E1).get(0).summary()).isEqualTo("披露用途改为“参与对上游的聚合披露”");
        assertThat(changes(E1).get(1).summary()).isEqualTo("披露用途改为“仅用于本企业自查与行业对标”");
        assertThat(notifiedItems()).containsExactly("用途", "用途");
        assertThat(captured.last().before()).containsEntry("状态", "开启·仅自查与对标");
        assertThat(captured.last().after()).containsEntry("状态", "开启·参与披露");
    }

    @Test
    void 变更披露用途_没有开启或者用途没有变_报3970_没开放的用途报3973() {
        as(admin(E1), () -> assertError(() -> service.changeUsage(ON_SHARE),
                PriceUploadErrorCode.PRICE_UPLOAD_TRANSITION_NOT_ALLOWED));
        open(E1, ON_SHARE);
        long before = rows();

        as(admin(E1), () -> {
            assertError(() -> service.changeUsage(ON_SHARE), PriceUploadErrorCode.PRICE_UPLOAD_TRANSITION_NOT_ALLOWED);
            assertError(() -> production.changeUsage(ON_SELF), PriceUploadErrorCode.PRICE_UPLOAD_USAGE_NOT_AVAILABLE);
            assertError(() -> service.changeUsage(null), PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
            assertError(() -> service.changeUsage(OFF), PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
        });
        assertThat(rows()).isEqualTo(before);
    }

    // ------------------------------------------------------------------ 范围

    @Test
    void 改范围_收拾规整以后存下_变更记录里能看出改成了什么_通知的是范围() {
        open(E1, ON_SHARE);
        notifications.clear();

        View view = call(admin(E1), () -> service.changeScope(
                new PriceScope(List.of("PIPE", "PIPE"), List.of(), List.of("730001"), List.of(" WH01"))));

        assertThat(view.setting().scope()).isEqualTo(PIPES_WH01);
        assertThat(stored(E1).scope()).isEqualTo(PIPES_WH01);
        assertThat(stored(E1).version()).isEqualTo(2L);
        PriceUploadChange change = changes(E1).get(0);
        assertThat(change.type()).isEqualTo(PriceUploadChange.Type.SCOPE);
        assertThat(change.summary()).isEqualTo("上传范围改为：大类 1 个、品名 不限、品牌 1 个、仓库 1 个");
        assertThat(change.detail()).isEqualTo(
                "{\"categories\":[\"PIPE\"],\"products\":[],\"mills\":[\"730001\"],\"warehouses\":[\"WH01\"]}");
        assertThat(change.scope()).contains(PIPES_WH01);
        assertThat(change.defaults()).isEmpty();
        assertThat(notifiedItems()).containsExactly("范围");
        assertThat(captured.last().before()).containsEntry("范围·大类", "不限");
        assertThat(captured.last().after()).containsEntry("范围·大类", "PIPE").containsEntry("范围·仓库", "WH01");
    }

    @Test
    void 改回不限() {
        call(admin(E1), () -> service.open(true, ON_SHARE, PIPES_WH01, null));
        clock.advance(Duration.ofMinutes(1));

        View view = call(admin(E1), () -> service.changeScope(PriceScope.UNRESTRICTED));

        assertThat(view.setting().scope().unrestricted()).isTrue();
        assertThat(changes(E1).get(0).summary()).isEqualTo("上传范围改为：不限");
    }

    @Test
    void 改范围_没有开启报3974_和现在一样报3976_没给报3977() {
        as(admin(E1), () -> assertError(() -> service.changeScope(PIPES_WH01),
                PriceUploadErrorCode.PRICE_UPLOAD_NOT_ENABLED));
        call(admin(E1), () -> service.open(true, ON_SHARE, PIPES_WH01, null));
        long before = rows();

        as(admin(E1), () -> {
            assertError(() -> service.changeScope(new PriceScope(List.of("PIPE"), List.of(), List.of("730001"),
                    List.of("WH01", "WH01"))), PriceUploadErrorCode.PRICE_UPLOAD_SAME_AS_CURRENT);
            assertError(() -> service.changeScope(null), PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
        });
        assertThat(rows()).isEqualTo(before);
    }

    @Test
    void 范围里有主数据不认的大类或品牌_写法不对的_报3975() {
        open(E1, ON_SHARE);
        unknownCategories.add("NO_SUCH");
        unknownMills.add("999");
        long before = rows();

        as(admin(E1), () -> {
            assertError(() -> service.changeScope(new PriceScope(List.of("PIPE", "NO_SUCH"), List.of(), List.of(),
                    List.of())), PriceUploadErrorCode.PRICE_UPLOAD_SCOPE_INVALID);
            assertError(() -> service.changeScope(new PriceScope(List.of(), List.of(), List.of("999"), List.of())),
                    PriceUploadErrorCode.PRICE_UPLOAD_SCOPE_INVALID);
            assertError(() -> service.changeScope(new PriceScope(List.of("pipe"), List.of(), List.of(), List.of())),
                    PriceUploadErrorCode.PRICE_UPLOAD_SCOPE_INVALID);
        });
        as(admin(E2), () -> assertError(() -> service.open(true, ON_SHARE,
                new PriceScope(List.of("NO_SUCH"), List.of(), List.of(), List.of()), null),
                PriceUploadErrorCode.PRICE_UPLOAD_SCOPE_INVALID));
        assertThat(rows()).isEqualTo(before);
        assertThat(store.find(E2)).isEmpty();
    }

    // ------------------------------------------------------------------ 口径默认值

    @Test
    void 改口径默认值_存下_记变更记录_留痕_不发通知() {
        open(E1, ON_SHARE);
        notifications.clear();

        View view = call(admin(E1), () -> service.changeDefaults(DELIVERED_SCALE));

        assertThat(view.setting().defaults()).isEqualTo(DELIVERED_SCALE);
        assertThat(stored(E1).defaults()).isEqualTo(DELIVERED_SCALE);
        PriceUploadChange change = changes(E1).get(0);
        assertThat(change.type()).isEqualTo(PriceUploadChange.Type.DEFAULTS);
        assertThat(change.summary()).isEqualTo("口径默认值改为：不含税、送到价、磅计");
        assertThat(change.detail()).isEqualTo("{\"taxIncluded\":false,\"priceTerm\":\"DELIVERED\",\"weightMode\":\"SCALE\"}");
        assertThat(change.defaults()).contains(DELIVERED_SCALE);
        assertThat(change.scope()).isEmpty();
        assertThat(captured.last().before()).containsEntry("口径", "含税、仓库自提价、理计");
        assertThat(captured.last().after()).containsEntry("口径", "不含税、送到价、磅计");
        assertThat(notifications.published()).as("通知事件只认开关、范围、用途").isEmpty();
    }

    @Test
    void 改口径默认值_没有开启报3974_和现在一样报3976_没给报3977() {
        as(admin(E1), () -> assertError(() -> service.changeDefaults(DELIVERED_SCALE),
                PriceUploadErrorCode.PRICE_UPLOAD_NOT_ENABLED));
        open(E1, ON_SHARE);
        long before = rows();

        as(admin(E1), () -> {
            assertError(() -> service.changeDefaults(PriceDefaults.INITIAL),
                    PriceUploadErrorCode.PRICE_UPLOAD_SAME_AS_CURRENT);
            assertError(() -> service.changeDefaults(null), PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
        });
        assertThat(rows()).isEqualTo(before);
    }

    // ------------------------------------------------------------------ 关闭

    @Test
    void 关闭_不清除_状态变关闭_范围和口径留着_没有清除请求() {
        call(admin(E1), () -> service.open(true, ON_SHARE, PIPES_WH01, DELIVERED_SCALE));
        clock.advance(Duration.ofMinutes(5));
        notifications.clear();

        CloseResult result = call(admin(E1), () -> service.close(false));

        assertThat(result.purge()).isNull();
        PriceUploadSetting setting = stored(E1);
        assertThat(result.view().setting()).isEqualTo(setting);
        assertThat(setting.status()).isEqualTo(OFF);
        assertThat(setting.closedAt()).isEqualTo(NOW.plusMinutes(5));
        assertThat(setting.openedAt()).as("上次开启的时间留着").isEqualTo(NOW);
        assertThat(setting.scope()).isEqualTo(PIPES_WH01);
        assertThat(setting.defaults()).isEqualTo(DELIVERED_SCALE);
        assertThat(changes(E1).get(0).summary()).isEqualTo("关闭价格上传");
        assertThat(changes(E1).get(0).type()).isEqualTo(PriceUploadChange.Type.SWITCH);
        assertThat(count(db.purgeTable())).isZero();
        assertThat(sent).isEmpty();
        assertThat(notifiedItems()).containsExactly("开关");
        assertThat(new PriceUploadReader(store).enabled(E1)).isFalse();
    }

    @Test
    void 关闭并清除_一次留痕_一行变更记录_一个全部范围的清除请求_提交以后才发消息() {
        open(E1, ON_SHARE);
        audit.clear();
        notifications.clear();

        CloseResult result = call(admin(E1), () -> service.close(true));

        assertThat(result.view().setting().status()).isEqualTo(OFF);
        assertThat(result.purge().dispatched()).isTrue();
        PricePurgeRequest request = result.purge().request();
        assertThat(request.range()).isEqualTo(PricePurgeRequest.Range.ALL);
        assertThat(request.beforeDate()).isNull();
        assertThat(request.status()).isEqualTo(PricePurgeRequest.Status.DISPATCHED);
        assertThat(request.enterpriseId()).isEqualTo(E1);
        assertThat(request.requestedAt()).isEqualTo(NOW.plusMinutes(1));
        assertThat(sent).containsExactly(PricePurgeMessage.of(request));
        assertThat(changes(E1)).hasSize(2);
        assertThat(changes(E1).get(0).type()).isEqualTo(PriceUploadChange.Type.SWITCH);
        assertThat(changes(E1).get(0).summary()).isEqualTo("关闭价格上传，并清除已上传的价格与金额（全部）");
        assertThat(audit.rows()).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(notifiedItems()).containsExactly("开关");
        assertThat(count(db.purgeTable())).isEqualTo(1L);
    }

    @Test
    void 已经关闭的再关闭_报3970_从来没有开过的也是() {
        as(admin(E1), () -> assertError(() -> service.close(false),
                PriceUploadErrorCode.PRICE_UPLOAD_TRANSITION_NOT_ALLOWED));
        open(E2, ON_SHARE);
        call(admin(E2), () -> service.close(false));
        long before = rows();

        as(admin(E2), () -> assertError(() -> service.close(true),
                PriceUploadErrorCode.PRICE_UPLOAD_TRANSITION_NOT_ALLOWED));
        assertThat(rows()).isEqualTo(before);
        assertThat(sent).isEmpty();
    }

    @Test
    void 关闭以后再开启_不给范围和口径就带出原来的_条款要重新确认() {
        call(admin(E1), () -> service.open(true, ON_SHARE, PIPES_WH01, DELIVERED_SCALE));
        clock.advance(Duration.ofMinutes(1));
        call(admin(E1), () -> service.close(false));
        clock.advance(Duration.ofDays(1));

        as(admin(E1), () -> assertError(() -> service.open(false, ON_SHARE, null, null),
                PriceUploadErrorCode.PRICE_UPLOAD_TERMS_NOT_CONFIRMED));
        View view = call(admin(E1), () -> service.open(true, ON_SHARE, null, null));

        assertThat(view.setting().status()).isEqualTo(ON_SHARE);
        assertThat(view.setting().scope()).isEqualTo(PIPES_WH01);
        assertThat(view.setting().defaults()).isEqualTo(DELIVERED_SCALE);
        assertThat(view.setting().termsConfirmedAt()).isEqualTo(NOW.plusMinutes(1).plusDays(1));
        assertThat(view.setting().openedAt()).isEqualTo(NOW.plusMinutes(1).plusDays(1));
        assertThat(view.setting().closedAt()).isNull();
        assertThat(view.setting().createdAt()).as("还是原来那一行").isEqualTo(NOW);
        assertThat(view.setting().version()).isEqualTo(3L);
        assertThat(view.setting()).isEqualTo(stored(E1));
        assertThat(count(db.settingTable())).isEqualTo(1L);
    }

    // ------------------------------------------------------------------ 清除

    @Test
    void 清除_全部_登记请求_记变更记录_留痕_发消息_开关的状态不变_不发通知() {
        open(E1, ON_SHARE);
        audit.clear();
        notifications.clear();

        PurgeResult result = call(admin(E1), () -> service.submitPurge(PricePurgeRequest.Range.ALL, null));

        assertThat(result.dispatched()).isTrue();
        PricePurgeRequest request = result.request();
        assertThat(request.status()).isEqualTo(PricePurgeRequest.Status.DISPATCHED);
        assertThat(request.dispatchedAt()).isEqualTo(NOW.plusMinutes(1));
        assertThat(request.completedAt()).isNull();
        assertThat(request.requestedBy()).isEqualTo(admin(E1).userId());
        assertThat(request.requestedByName()).isEqualTo("下游成员");
        assertThat(purges.find(request.requestId())).contains(request);
        assertThat(sent).containsExactly(new PricePurgeMessage(request.requestId(), E1, PricePurgeRequest.Range.ALL,
                null, NOW.plusMinutes(1)));
        assertThat(stored(E1).status()).isEqualTo(ON_SHARE);
        assertThat(stored(E1).version()).as("清除不动设置").isEqualTo(1L);
        PriceUploadChange change = changes(E1).get(0);
        assertThat(change.type()).isEqualTo(PriceUploadChange.Type.PURGE);
        assertThat(change.summary()).isEqualTo("清除已上传的价格与金额（全部）");
        assertThat(audit.rows()).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(audit.rows().get(0).event().objectType()).isEqualTo(PriceUploadService.OBJECT_PURGE);
        assertThat(audit.rows().get(0).event().objectId()).isEqualTo(String.valueOf(request.requestId()));
        assertThat(captured.last().after()).containsEntry("状态", "开启·参与披露").containsEntry("清除范围", "全部");
        assertThat(notifications.published()).isEmpty();
    }

    @Test
    void 清除_关闭着也可以_从来没有开过的也可以() {
        PurgeResult never = call(admin(E1), () -> service.submitPurge(PricePurgeRequest.Range.ALL, null));
        open(E2, ON_SHARE);
        call(admin(E2), () -> service.close(false));
        PurgeResult closed = call(admin(E2), () -> service.submitPurge(PricePurgeRequest.Range.ALL, null));

        assertThat(never.request().status()).isEqualTo(PricePurgeRequest.Status.DISPATCHED);
        assertThat(closed.request().status()).isEqualTo(PricePurgeRequest.Status.DISPATCHED);
        assertThat(store.find(E1)).as("清除不建设置的行").isEmpty();
        assertThat(stored(E2).status()).isEqualTo(OFF);
        assertThat(sent).hasSize(2);
    }

    @Test
    void 清除_指定业务日期之前() {
        PurgeResult result = call(admin(E1),
                () -> service.submitPurge(PricePurgeRequest.Range.BEFORE_DATE, TODAY.minusDays(30)));

        assertThat(result.request().range()).isEqualTo(PricePurgeRequest.Range.BEFORE_DATE);
        assertThat(result.request().beforeDate()).isEqualTo(TODAY.minusDays(30));
        assertThat(sent.get(0).beforeDate()).isEqualTo(TODAY.minusDays(30));
        assertThat(changes(E1).get(0).summary()).isEqualTo("清除已上传的价格与金额（业务日期早于 2026-11-01 的）");
        assertThat(call(admin(E1), () -> service.submitPurge(PricePurgeRequest.Range.BEFORE_DATE, TODAY))
                .request().beforeDate()).as("今天也行").isEqualTo(TODAY);
    }

    @Test
    void 清除范围不对_报3978_没写范围报3977() {
        as(admin(E1), () -> {
            assertError(() -> service.submitPurge(PricePurgeRequest.Range.BEFORE_DATE, null),
                    PriceUploadErrorCode.PRICE_PURGE_RANGE_INVALID);
            assertError(() -> service.submitPurge(PricePurgeRequest.Range.BEFORE_DATE, TODAY.plusDays(1)),
                    PriceUploadErrorCode.PRICE_PURGE_RANGE_INVALID);
            assertError(() -> service.submitPurge(PricePurgeRequest.Range.ALL, TODAY),
                    PriceUploadErrorCode.PRICE_PURGE_RANGE_INVALID);
            assertError(() -> service.submitPurge(null, null), PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
        });
        assertThat(rows()).isZero();
        assertThat(sent).isEmpty();
    }

    @Test
    void 清除消息的出口没有接上_请求照样收下_停在已登记_之后补发() {
        connected.set(false);

        PurgeResult first = call(admin(E1), () -> service.submitPurge(PricePurgeRequest.Range.ALL, null));
        clock.advance(Duration.ofMinutes(1));
        PurgeResult second = call(admin(E2),
                () -> service.submitPurge(PricePurgeRequest.Range.BEFORE_DATE, TODAY.minusDays(1)));

        assertThat(first.dispatched()).isFalse();
        assertThat(first.request().status()).isEqualTo(PricePurgeRequest.Status.REQUESTED);
        assertThat(first.request().dispatchedAt()).isNull();
        assertThat(second.request().status()).isEqualTo(PricePurgeRequest.Status.REQUESTED);
        assertThat(sent).isEmpty();
        assertThat(changes(E1)).as("变更记录照记").hasSize(1);
        assertThat(dispatcher.redispatch(10)).as("还没接上，补发不出去").isZero();

        connected.set(true);
        clock.advance(Duration.ofMinutes(10));
        assertThat(dispatcher.redispatch(10)).isEqualTo(2);

        assertThat(sent).extracting(PricePurgeMessage::requestId)
                .as("先提交的先发").containsExactly(first.request().requestId(), second.request().requestId());
        assertThat(purges.find(first.request().requestId()).orElseThrow().status())
                .isEqualTo(PricePurgeRequest.Status.DISPATCHED);
        assertThat(purges.find(first.request().requestId()).orElseThrow().dispatchedAt())
                .isEqualTo(NOW.plusMinutes(11));
        assertThat(dispatcher.redispatch(10)).as("发过的不再发").isZero();
        assertThat(sent).hasSize(2);
    }

    @Test
    void 发消息的时候出错_不报错给页面_请求留着等补发() {
        publishFails.set(true);

        PurgeResult result = call(admin(E1), () -> service.submitPurge(PricePurgeRequest.Range.ALL, null));

        assertThat(result.dispatched()).isFalse();
        assertThat(result.request().status()).isEqualTo(PricePurgeRequest.Status.REQUESTED);
        assertThat(audit.rows()).extracting(InMemoryAuditLogger.Row::outcome)
                .as("请求已经登记，留痕是成功").containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(dispatcher.redispatch(10)).isZero();

        publishFails.set(false);
        assertThat(dispatcher.redispatch(10)).isEqualTo(1);
    }

    @Test
    void 清除请求的状态只往前走() {
        connected.set(false);
        PricePurgeRequest request = call(admin(E1),
                () -> service.submitPurge(PricePurgeRequest.Range.ALL, null)).request();

        assertThat(purges.markCompleted(request.requestId(), NOW)).as("没交出去的不能直接标清完").isFalse();
        assertThat(purges.markDispatched(request.requestId(), NOW.plusMinutes(1))).isTrue();
        assertThat(purges.markDispatched(request.requestId(), NOW.plusMinutes(2))).as("不重复标").isFalse();
        assertThat(purges.markCompleted(request.requestId(), NOW.plusMinutes(3))).isTrue();
        assertThat(purges.markCompleted(request.requestId(), NOW.plusMinutes(4))).isFalse();
        assertThat(purges.markDispatched(request.requestId(), NOW.plusMinutes(5))).as("退不回去").isFalse();

        PricePurgeRequest done = purges.find(request.requestId()).orElseThrow();
        assertThat(done.status()).isEqualTo(PricePurgeRequest.Status.COMPLETED);
        assertThat(done.dispatchedAt()).isEqualTo(NOW.plusMinutes(1));
        assertThat(done.completedAt()).isEqualTo(NOW.plusMinutes(3));
        assertThat(dispatcher.dispatch(done)).as("不是已登记的不发").isFalse();
        assertThat(sent).isEmpty();
    }

    // ------------------------------------------------------------------ 只经营非钢材的企业

    @Test
    void 只经营非钢材的企业_能看到不适用_改的都报3979() {
        View view = view(NON_STEEL);
        assertThat(view.applicable()).isFalse();
        assertThat(view.setting().status()).isEqualTo(OFF);

        as(admin(NON_STEEL), () -> {
            assertError(() -> service.open(true, ON_SHARE, null, null),
                    PriceUploadErrorCode.PRICE_UPLOAD_NOT_APPLICABLE);
            assertError(() -> service.close(false), PriceUploadErrorCode.PRICE_UPLOAD_NOT_APPLICABLE);
            assertError(() -> service.changeUsage(ON_SELF), PriceUploadErrorCode.PRICE_UPLOAD_NOT_APPLICABLE);
            assertError(() -> service.changeScope(PIPES_WH01), PriceUploadErrorCode.PRICE_UPLOAD_NOT_APPLICABLE);
            assertError(() -> service.changeDefaults(DELIVERED_SCALE),
                    PriceUploadErrorCode.PRICE_UPLOAD_NOT_APPLICABLE);
            assertError(() -> service.submitPurge(PricePurgeRequest.Range.ALL, null),
                    PriceUploadErrorCode.PRICE_UPLOAD_NOT_APPLICABLE);
        });
        assertThat(rows()).isZero();
        assertThat(audit.rows()).isEmpty();
    }

    // ------------------------------------------------------------------ 权限、企业隔离

    @Test
    void 只有企业管理员能看能改_别的下游角色和平台的人都进不来() {
        open(E1, ON_SHARE);
        long before = rows();

        for (Role role : List.of(Role.DN_DATA, Role.DN_INTEGRATOR, Role.DN_READONLY)) {
            as(downstream(E1, role), () -> {
                assertError(() -> service.view(), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.changes(null, 10), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.purgeRequests(null, 10), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.close(false), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.changeScope(PIPES_WH01), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.changeDefaults(DELIVERED_SCALE), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.changeUsage(ON_SELF), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.submitPurge(PricePurgeRequest.Range.ALL, null), CommonErrorCode.FORBIDDEN);
            });
        }
        as(downstream(E2, Role.DN_DATA), () -> assertError(() -> service.open(true, ON_SHARE, null, null),
                CommonErrorCode.FORBIDDEN));
        as(operator(77L), () -> {
            assertError(() -> service.view(), CommonErrorCode.FORBIDDEN);
            assertError(() -> service.close(false), CommonErrorCode.FORBIDDEN);
        });
        assertThat(catchThrowable(() -> service.view())).as("没有登录").isInstanceOf(BizException.class);

        assertThat(rows()).isEqualTo(before);
        assertThat(stored(E1).status()).isEqualTo(ON_SHARE);
        assertThat(sent).isEmpty();
    }

    @Test
    void 各家企业只看得到只动得了自己的() {
        call(admin(E1), () -> service.open(true, ON_SHARE, PIPES_WH01, null));
        call(admin(E1), () -> service.submitPurge(PricePurgeRequest.Range.ALL, null));

        assertThat(view(E2).setting().status()).isEqualTo(OFF);
        assertThat(changes(E2)).isEmpty();
        assertThat(call(admin(E2), () -> service.purgeRequests(null, 10)).items()).isEmpty();
        as(admin(E2), () -> assertError(() -> service.close(false),
                PriceUploadErrorCode.PRICE_UPLOAD_TRANSITION_NOT_ALLOWED));

        open(E2, ON_SHARE);
        call(admin(E2), () -> service.close(false));
        assertThat(stored(E1).status()).as("别家关闭不影响这一家").isEqualTo(ON_SHARE);
        assertThat(changes(E1)).hasSize(2);
        assertThat(changes(E2)).hasSize(2);
    }

    // ------------------------------------------------------------------ 并发、事务

    @Test
    void 读到以后更新之前被别人改了_报3971_自己的改动一点不留() {
        open(E1, ON_SHARE);
        long before = rows();
        notifications.clear();
        // 别的操作抢先把范围改了（版本号加了 1）
        beforeTx.set(() -> db.admin().update("UPDATE " + db.settingTable()
                + " SET scope_warehouses = '[\"WH09\"]', setting_version = setting_version + 1 WHERE enterprise_id = ?",
                E1));

        as(admin(E1), () -> assertError(() -> service.changeDefaults(DELIVERED_SCALE),
                PriceUploadErrorCode.PRICE_UPLOAD_CONFLICT));

        assertThat(rows()).isEqualTo(before);
        assertThat(stored(E1).defaults()).isEqualTo(PriceDefaults.INITIAL);
        assertThat(stored(E1).scope().warehouses()).containsExactly("WH09");
        assertThat(notifications.published()).isEmpty();
        assertThat(audit.rows().get(audit.rows().size() - 1).outcome()).isEqualTo(AuditOutcome.FAILURE);
    }

    @Test
    void 读到以后更新之前被别人关掉了_关闭并清除报3971_清除请求不留() {
        open(E1, ON_SHARE);
        beforeTx.set(() -> db.admin().update("UPDATE " + db.settingTable()
                + " SET status = 'OFF', setting_version = setting_version + 1 WHERE enterprise_id = ?", E1));

        as(admin(E1), () -> assertError(() -> service.close(true), PriceUploadErrorCode.PRICE_UPLOAD_CONFLICT));

        assertThat(count(db.purgeTable())).isZero();
        assertThat(changes(E1)).hasSize(1);
        assertThat(sent).isEmpty();
    }

    @Test
    void 第一次开启时别人抢先开了_报3971() {
        beforeTx.set(() -> db.admin().update("INSERT INTO " + db.settingTable()
                + " (enterprise_id, status, scope_categories, scope_products, scope_mills, scope_warehouses, "
                + "default_tax_included, default_price_term, default_weight_mode, setting_version, created_at, "
                + "updated_at) VALUES (?, 'ON_SHARE', '[]', '[]', '[]', '[]', 1, 'EX_WAREHOUSE', 'THEORETICAL', 1, "
                + "NOW(3), NOW(3))", E1));

        as(admin(E1), () -> assertError(() -> service.open(true, ON_SHARE, PIPES_WH01, null),
                PriceUploadErrorCode.PRICE_UPLOAD_CONFLICT));

        assertThat(stored(E1).scope()).isEqualTo(PriceScope.UNRESTRICTED);
        assertThat(count(db.changeTable())).isZero();
        assertThat(notifications.published()).isEmpty();
    }

    @Test
    void 八个人同时开启同一家企业_只有一个成功_别的报3970或3971() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<Object> task = () -> {
                    start.await();
                    try {
                        return call(admin(E1), () -> service.open(true, ON_SHARE, null, null));
                    } catch (BizException e) {
                        return e.errorCode();
                    }
                };
                futures.add(pool.submit(task));
            }
            start.countDown();
            int succeeded = 0;
            for (Future<Object> future : futures) {
                Object outcome = future.get(60, TimeUnit.SECONDS);
                if (outcome instanceof View) {
                    succeeded++;
                } else {
                    assertThat(outcome).isIn(PriceUploadErrorCode.PRICE_UPLOAD_CONFLICT,
                            PriceUploadErrorCode.PRICE_UPLOAD_TRANSITION_NOT_ALLOWED);
                }
            }
            assertThat(succeeded).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count(db.settingTable())).isEqualTo(1L);
        assertThat(count(db.changeTable())).isEqualTo(1L);
        assertThat(stored(E1).version()).isEqualTo(1L);
        assertThat(notifications.of(NotifyEvent.DN_PRICE_SETTING_CHANGED)).hasSize(1);
    }

    @Test
    void 留痕写不进去_什么都不改() {
        open(E1, ON_SHARE);
        long before = rows();
        notifications.clear();
        audit.failWrites(true);

        as(admin(E1), () -> {
            assertThat(catchThrowable(() -> service.close(true))).isInstanceOf(BizException.class);
            assertThat(catchThrowable(() -> service.changeScope(PIPES_WH01))).isInstanceOf(BizException.class);
            assertThat(catchThrowable(() -> service.changeDefaults(DELIVERED_SCALE))).isInstanceOf(BizException.class);
            assertThat(catchThrowable(() -> service.submitPurge(PricePurgeRequest.Range.ALL, null)))
                    .isInstanceOf(BizException.class);
        });
        as(admin(E2), () -> assertThat(catchThrowable(() -> service.open(true, ON_SHARE, null, null)))
                .isInstanceOf(BizException.class));
        audit.failWrites(false);

        assertThat(rows()).isEqualTo(before);
        assertThat(stored(E1).status()).isEqualTo(ON_SHARE);
        assertThat(store.find(E2)).isEmpty();
        assertThat(notifications.published()).isEmpty();
        assertThat(sent).isEmpty();
    }

    // ------------------------------------------------------------------ 变更记录、清除请求的翻页

    @Test
    void 变更记录翻页_新的在前_不重不漏_页大小不对报3977() {
        open(E1, ON_SHARE);
        for (int i = 0; i < 6; i++) {
            boolean toSelf = i % 2 == 0;
            call(admin(E1), () -> service.changeUsage(toSelf ? ON_SELF : ON_SHARE));
            clock.advance(Duration.ofMinutes(1));
        }
        open(E2, ON_SHARE);

        List<Long> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            String at = cursor;
            KeysetPage<PriceUploadChange> page = call(admin(E1), () -> service.changes(at, 3));
            page.items().forEach(change -> {
                assertThat(change.enterpriseId()).isEqualTo(E1);
                seen.add(change.changeId());
            });
            cursor = page.nextCursor();
            pages++;
        } while (cursor != null && pages < 10);

        assertThat(pages).isEqualTo(3);
        assertThat(seen).hasSize(7).doesNotHaveDuplicates().isSortedAccordingTo((a, b) -> Long.compare(b, a));
        as(admin(E1), () -> {
            assertError(() -> service.changes(null, 0), PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
            assertError(() -> service.changes(null, PriceUploadService.MAX_PAGE_SIZE + 1),
                    PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
            assertError(() -> service.purgeRequests(null, 0), PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID);
        });
    }

    @Test
    void 清除请求翻页_新的在前_不重不漏() {
        for (int i = 0; i < 5; i++) {
            call(admin(E1), () -> service.submitPurge(PricePurgeRequest.Range.ALL, null));
            clock.advance(Duration.ofMinutes(1));
        }
        call(admin(E2), () -> service.submitPurge(PricePurgeRequest.Range.ALL, null));

        KeysetPage<PricePurgeRequest> first = call(admin(E1), () -> service.purgeRequests(null, 2));
        KeysetPage<PricePurgeRequest> second = call(admin(E1), () -> service.purgeRequests(first.nextCursor(), 2));
        KeysetPage<PricePurgeRequest> third = call(admin(E1), () -> service.purgeRequests(second.nextCursor(), 2));

        List<Long> seen = new ArrayList<>();
        List.of(first, second, third).forEach(page -> page.items().forEach(each -> {
            assertThat(each.enterpriseId()).isEqualTo(E1);
            seen.add(each.requestId());
        }));
        assertThat(seen).hasSize(5).doesNotHaveDuplicates().isSortedAccordingTo((a, b) -> Long.compare(b, a));
        assertThat(first.hasMore()).isTrue();
        assertThat(third.hasMore()).isFalse();
    }

    // ------------------------------------------------------------------ 留痕里没有不该有的东西

    @Test
    void 操作人没有登记姓名的_记成空_姓名太长的截到列宽() {
        CurrentUser noName = new CurrentUser(55L, E1,
                PortalSide.DOWNSTREAM, Set.of(Role.DN_ADMIN.code()), "dn-55", "  ");
        CurrentUser longName = new CurrentUser(56L, E2,
                PortalSide.DOWNSTREAM, Set.of(Role.DN_ADMIN.code()), "dn-56", "名".repeat(80));

        call(noName, () -> service.open(true, ON_SHARE, null, null));
        call(longName, () -> service.open(true, ON_SHARE, null, null));

        assertThat(stored(E1).openedByName()).isNull();
        assertThat(changes(E1).get(0).changedByName()).isNull();
        assertThat(stored(E2).openedByName()).hasSize(64);
        assertThat(changes(E2).get(0).changedByName()).hasSize(64);
    }

    @Test
    void 范围很长的时候留痕里只列前十个和总数() {
        List<String> warehouses = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            warehouses.add(String.format("WH%02d", i));
        }
        call(admin(E1), () -> service.open(true, ON_SHARE,
                new PriceScope(List.of(), List.of(), List.of(), warehouses), null));

        assertThat(captured.last().after().get("范围·仓库")).startsWith("WH00、WH01").endsWith("等 30 个")
                .doesNotContain("WH10");
        assertThat(stored(E1).scope().warehouses()).hasSize(30);
    }

    // ------------------------------------------------------------------ 上传设置查询里价格那一块

    @Test
    void 上传设置查询里的价格那一块_没开是关闭而且范围口径都不给_开了给范围和口径_关了又不给() {
        PriceUploadSettingLookup lookup = new PriceUploadSettingLookup(new PriceUploadReader(store));

        assertThat(lookup.priceOf(E1, AccessEnv.PROD, "ERP-A")).isEqualTo(UploadSettingPrice.OFF);

        call(admin(E1), () -> service.open(true, ON_SHARE, PIPES_WH01, DELIVERED_SCALE));
        UploadSettingPrice on = lookup.priceOf(E1, AccessEnv.PROD, "ERP-A");
        assertThat(on.enabled()).isTrue();
        assertThat(on.scope().categories()).containsExactly("PIPE");
        assertThat(on.scope().products()).isEmpty();
        assertThat(on.scope().mills()).containsExactly("730001");
        assertThat(on.scope().warehouses()).containsExactly("WH01");
        assertThat(on.defaults().taxIncluded()).isFalse();
        assertThat(on.defaults().priceTerm()).isEqualTo("DELIVERED");
        assertThat(on.defaults().weightMode()).isEqualTo("磅计");
        assertThat(lookup.priceOf(E1, AccessEnv.SANDBOX, "ERP-B")).as("不分环境、不分来源系统").isEqualTo(on);
        assertThat(lookup.priceOf(E2, AccessEnv.PROD, "ERP-A")).as("别家的不受影响")
                .isEqualTo(UploadSettingPrice.OFF);

        clock.advance(Duration.ofMinutes(1));
        call(admin(E1), () -> service.close(false));
        assertThat(lookup.priceOf(E1, AccessEnv.PROD, "ERP-A")).isEqualTo(UploadSettingPrice.OFF);
    }
}
