package com.sdp.access.rule;

import static com.sdp.access.AccessTestKit.admin;
import static com.sdp.access.AccessTestKit.as;
import static com.sdp.access.AccessTestKit.assertError;
import static com.sdp.access.AccessTestKit.call;
import static com.sdp.access.AccessTestKit.downstream;
import static com.sdp.access.AccessTestKit.operator;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.sdp.access.AccessTestKit.CapturingAudit;
import com.sdp.access.AccessTestKit.TestClock;
import com.sdp.access.AccessTestKit.TestIds;
import com.sdp.access.AccessTime;
import com.sdp.access.rule.UploadRuleQueryService.Filtered;
import com.sdp.access.rule.UploadRuleService.Overview;
import com.sdp.access.rule.UploadRuleService.Timing;
import com.sdp.access.rule.UploadRuleService.VersionView;
import com.sdp.access.rule.persistence.biz.JdbcUploadRuleStore;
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
import com.sdp.common.paging.KeysetPage;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 上传条件规则的全部规则在真的 TiDB 上：改草稿、试算、保存成新版本、指定生效时间、取消待生效、到时间生效、回滚、
 * 某一刻执行哪个版本、拿它过滤上传来的数据、权限、并发、留痕。
 * 表是照迁移脚本建的临时表（it_rul_svc_ 开头），读写用业务后台服务的真实账号；审计是内存里的替身。
 * 企业标识在这条线专用的 9655000 到 9659999 里。
 */
@SdpIntegrationTest
class UploadRuleServiceIT {

    /** 东八区 2026-12-01 10:00。 */
    private static final Instant START = Instant.parse("2026-12-01T02:00:00Z");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 10, 0);
    private static final LocalDate TODAY = NOW.toLocalDate();
    private static final long E1 = 9_655_101L;
    private static final long E2 = 9_655_102L;
    private static final UploadRuleDataType SALES = UploadRuleDataType.SALES;
    private static final UploadRuleDataType INVENTORY = UploadRuleDataType.INVENTORY;

    private static final UploadRuleCondition ONLY_HRC = new UploadRuleCondition(UploadRuleMode.INCLUDE,
            UploadRuleDim.CATEGORY, UploadRuleOp.IN, List.of("HRC"), List.of("热轧板卷"));
    private static final UploadRuleCondition ONLY_WH01 = new UploadRuleCondition(UploadRuleMode.INCLUDE,
            UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, List.of("WH01"));
    private static final UploadRuleCondition NO_BIG = new UploadRuleCondition(UploadRuleMode.EXCLUDE,
            UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, List.of("500"));
    private static final UploadRuleCondition NO_MILL12 = new UploadRuleCondition(UploadRuleMode.EXCLUDE,
            UploadRuleDim.MILL, UploadRuleOp.IN, List.of("12"), List.of("北辰"));

    private static UploadRuleItDb db;

    private final TestClock clock = new TestClock(START);
    private final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    private final CapturingAudit captured = new CapturingAudit(audit);
    private final AtomicInteger lookbackDays = new AtomicInteger(7);
    private final AtomicReference<Runnable> beforeTx = new AtomicReference<>();
    private final AtomicReference<UploadRuleTrialSource> trialSource = new AtomicReference<>(UploadRuleTrialSource.NONE);
    private final AtomicBoolean nonSteelOnly = new AtomicBoolean();
    private final AtomicBoolean noInventory = new AtomicBoolean();
    private final Map<UploadRuleDim, Map<String, String>> masterData = new LinkedHashMap<>();
    private final List<String> heard = new ArrayList<>();
    private final AtomicBoolean listenerFails = new AtomicBoolean();

    private JdbcUploadRuleStore store;
    private UploadRuleService service;
    private UploadRuleActivator activator;
    private UploadRuleQueryService queries;

    @BeforeAll
    static void createTables() {
        db = UploadRuleItDb.create("it_rul_svc_");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        store = db.store();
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
        UploadRuleValueLookup lookup = new UploadRuleValueLookup() {
            @Override
            public Optional<Map<String, String>> known(UploadRuleDim dim, Collection<String> values) {
                return Optional.ofNullable(masterData.get(dim));
            }
        };
        UploadRuleTrialSource source = new UploadRuleTrialSource() {
            @Override
            public Optional<Impact> impact(long enterpriseId, UploadRuleDataType dataType,
                    List<UploadRuleCondition> proposed, LocalDate from, LocalDate to) {
                return trialSource.get().impact(enterpriseId, dataType, proposed, from, to);
            }

            @Override
            public Optional<NoDataDays> noDataDays(long enterpriseId, List<UploadRuleCondition> salesRule,
                    List<UploadRuleCondition> inventoryRule, LocalDate from, LocalDate to) {
                return trialSource.get().noDataDays(enterpriseId, salesRule, inventoryRule, from, to);
            }
        };
        UploadRuleEnterpriseTraits traits = new UploadRuleEnterpriseTraits() {
            @Override
            public boolean nonSteelOnly(long enterpriseId) {
                return nonSteelOnly.get();
            }

            @Override
            public boolean noInventoryBusiness(long enterpriseId) {
                return noInventory.get();
            }
        };
        UploadRuleListener listener = (enterpriseId, dataType, first) -> {
            if (listenerFails.get()) {
                throw new IllegalStateException("听的一方出错了");
            }
            heard.add(enterpriseId + "/" + dataType + "/" + first);
        };
        activator = new UploadRuleActivator(store, db.appTransaction(), captured, clock);
        service = new UploadRuleService(store, activator, tx, captured, new TestIds(), lookbackDays::get, lookup,
                source, traits, List.of(listener), clock);
        queries = new UploadRuleQueryService(store, clock);
    }

    // ------------------------------------------------------------------ 小工具

    private UploadRuleVersion draft(long enterpriseId, UploadRuleDataType type, UploadRuleCondition... conditions) {
        return call(admin(enterpriseId), () -> service.putDraft(type, List.of(conditions)));
    }

    private UploadRuleTrial trial(long enterpriseId, UploadRuleDataType type) {
        return call(admin(enterpriseId), () -> service.trial(type));
    }

    private UploadRuleVersion save(long enterpriseId, UploadRuleDataType type, Timing timing, LocalDateTime at) {
        return call(admin(enterpriseId), () -> service.save(type, timing, at, null));
    }

    /** 改草稿、试算、立即生效，一口气做完；做完把时钟往后拨一分钟（两个版本的生效时间不能一样）。 */
    private UploadRuleVersion saveNow(long enterpriseId, UploadRuleDataType type, UploadRuleCondition... conditions) {
        draft(enterpriseId, type, conditions);
        trial(enterpriseId, type);
        UploadRuleVersion saved = save(enterpriseId, type, Timing.NOW, null);
        clock.advance(Duration.ofMinutes(1));
        return saved;
    }

    /** 改草稿、试算、存成到某个时刻生效。 */
    private UploadRuleVersion saveAt(long enterpriseId, UploadRuleDataType type, LocalDateTime at,
            UploadRuleCondition... conditions) {
        draft(enterpriseId, type, conditions);
        trial(enterpriseId, type);
        return save(enterpriseId, type, Timing.AT, at);
    }

    private Overview overview(long enterpriseId, UploadRuleDataType type) {
        return call(admin(enterpriseId), () -> service.overview(type));
    }

    private UploadRuleVersion stored(long versionId) {
        return store.find(versionId).orElseThrow();
    }

    private long rows() {
        return db.admin().queryForObject("SELECT COUNT(version_id) FROM " + db.table(), Long.class);
    }

    private Integer openMarker(long versionId) {
        return db.admin().queryForObject("SELECT open_marker FROM " + db.table() + " WHERE version_id = ?",
                Integer.class, versionId);
    }

    private void at(LocalDateTime time) {
        clock.set(time.atZone(AccessTime.ZONE).toInstant());
    }

    private LocalDateTime now() {
        return AccessTime.now(clock);
    }

    private static UploadRuleRow row(String category, String warehouse, String mill, String tons) {
        return new UploadRuleRow(TODAY, category, null, null, mill, warehouse, null, null, null, "TONNAGE", "PLATE",
                null, new BigDecimal(tons), null, Map.of());
    }

    private static void assertErrorMessage(Runnable call, UploadRuleErrorCode code, String message) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(BizException.class, e -> {
            assertThat(e.errorCode()).isEqualTo(code);
            assertThat(e.getMessage()).contains(message);
        });
    }

    // ------------------------------------------------------------------ 从来没有设过规则

    @Test
    void 从来没有设过规则_没有版本_全量上传_看一眼不往表里写东西() {
        Overview overview = overview(E1, SALES);
        assertThat(overview.dataType()).isEqualTo(SALES);
        assertThat(overview.now()).isEqualTo(NOW);
        assertThat(overview.effective()).isNull();
        assertThat(overview.pending()).isNull();
        assertThat(overview.draft()).isNull();
        assertThat(overview.draftAdded()).isEmpty();
        assertThat(overview.draftRemoved()).isEmpty();
        assertThat(call(admin(E1), () -> service.page(SALES, null, 20)).items()).isEmpty();
        assertThat(queries.effectiveAt(E1, SALES, null)).isEmpty();

        List<UploadRuleRow> rows = List.of(row("HRC", "WH01", "11", "3"), row("CRC", "WH02", "12", "900"));
        Filtered<UploadRuleRow> filtered = queries.filter(E1, SALES, false, NOW, rows, each -> each);
        assertThat(filtered.kept()).isEqualTo(rows);
        assertThat(filtered.filtered()).isZero();
        assertThat(filtered.undetermined()).isZero();
        assertThat(filtered.versionNo()).isNull();
        assertThat(rows()).isZero();
        assertThat(audit.rows()).isEmpty();
    }

    // ------------------------------------------------------------------ 改草稿

    @Test
    void 改草稿_没有就新建_内容整理过_修改人和时间记下来_留痕_现在执行的规则不受影响() {
        UploadRuleVersion draft = draft(E1, SALES, NO_BIG, ONLY_HRC);

        UploadRuleVersion row = stored(draft.versionId());
        assertThat(row).isEqualTo(draft);
        assertThat(row.enterpriseId()).isEqualTo(E1);
        assertThat(row.dataType()).isEqualTo(SALES);
        assertThat(row.status()).isEqualTo(UploadRuleStatus.DRAFT);
        assertThat(row.versionNo()).isNull();
        assertThat(row.conditions()).as("只上传的排在排除的前面").containsExactly(ONLY_HRC, NO_BIG);
        assertThat(row.contentDigest()).isEqualTo(UploadRuleConditions.digest(List.of(ONLY_HRC, NO_BIG)));
        assertThat(row.trialed()).isFalse();
        assertThat(row.effectiveAt()).isNull();
        assertThat(row.editedBy()).isEqualTo(admin(E1).userId());
        assertThat(row.editedByName()).isEqualTo("下游成员");
        assertThat(row.editedByRole()).isEqualTo("DN_ADMIN");
        assertThat(row.editedAt()).isEqualTo(NOW);
        assertThat(openMarker(draft.versionId())).isEqualTo(1);
        assertThat(db.admin().queryForObject("SELECT condition_count FROM " + db.table() + " WHERE version_id = ?",
                Integer.class, draft.versionId())).isEqualTo(2);

        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.UPLOAD_RULE_CHANGE);
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(rows.get(0).event().objectType()).isEqualTo("UPLOAD_RULE_VERSION");
        assertThat(rows.get(0).event().objectId()).isEqualTo(Long.toString(draft.versionId()));
        assertThat(rows.get(0).event().summary()).isEqualTo("修改上传条件规则（销售）的草稿");
        assertThat(rows.get(0).actor().userId()).isEqualTo(admin(E1).userId());
        assertThat(captured.last().before()).isEmpty();
        assertThat(captured.last().after()).containsEntry("状态", "DRAFT").containsEntry("条件数", "2")
                .containsEntry("条件", "只上传：大类 属于 热轧板卷；排除：单笔吨位 大于 500 吨").doesNotContainKey("版本号");

        Overview overview = overview(E1, SALES);
        assertThat(overview.effective()).isNull();
        assertThat(overview.draft().version()).isEqualTo(draft);
        assertThat(overview.draft().status()).isEqualTo(UploadRuleStatus.DRAFT);
        assertThat(overview.draft().cancellable()).isFalse();
        assertThat(overview.draft().canRollback()).isFalse();
        assertThat(overview.draftAdded()).containsExactly(ONLY_HRC, NO_BIG);
        assertThat(overview.draftRemoved()).isEmpty();
        assertThat(queries.effectiveAt(E1, SALES, null)).as("草稿不执行").isEmpty();
        assertThat(call(admin(E1), () -> service.page(SALES, null, 20)).items()).as("版本历史里没有草稿").isEmpty();
    }

    @Test
    void 改草稿_已有草稿就整份换掉_还是那一行_内容一样的不动() {
        UploadRuleVersion first = draft(E1, SALES, ONLY_HRC);
        clock.advance(Duration.ofMinutes(5));
        UploadRuleVersion second = call(downstream(E1, Role.DN_DATA), () -> service.putDraft(SALES, List.of(NO_BIG)));

        assertThat(second.versionId()).isEqualTo(first.versionId());
        assertThat(rows()).isEqualTo(1);
        UploadRuleVersion row = stored(first.versionId());
        assertThat(row.conditions()).containsExactly(NO_BIG);
        assertThat(row.editedBy()).isEqualTo(downstream(E1, Role.DN_DATA).userId());
        assertThat(row.editedByRole()).isEqualTo("DN_DATA");
        assertThat(row.editedAt()).isEqualTo(NOW.plusMinutes(5));
        assertThat(row.createdAt()).isEqualTo(NOW);
        assertThat(captured.last().before()).containsEntry("条件", "只上传：大类 属于 热轧板卷");
        assertThat(captured.last().after()).containsEntry("条件", "排除：单笔吨位 大于 500 吨");

        // 内容一样（名称不一样不算）：什么都不改，也不多留一条痕
        audit.clear();
        clock.advance(Duration.ofMinutes(5));
        UploadRuleVersion same = draft(E1, SALES, new UploadRuleCondition(UploadRuleMode.EXCLUDE,
                UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, List.of(" 500.0 ")));
        assertThat(same).isEqualTo(row);
        assertThat(stored(first.versionId())).isEqualTo(row);
        assertThat(audit.rows()).isEmpty();
    }

    @Test
    void 改草稿_条件不对的报3969_不留痕_不建草稿() {
        as(admin(E1), () -> {
            assertError(() -> service.putDraft(INVENTORY, List.of(NO_BIG)),
                    UploadRuleErrorCode.UPLOAD_RULE_CONDITION_INVALID);
            assertError(() -> service.putDraft(SALES, List.of(ONLY_HRC, ONLY_HRC)),
                    UploadRuleErrorCode.UPLOAD_RULE_CONDITION_INVALID);
            assertError(() -> service.putDraft(null, List.of()), UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID);
            assertError(() -> service.putDraft(SALES, null), UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID);
        });
        assertThat(rows()).isZero();
        assertThat(audit.rows()).as("校验没过的不留痕").isEmpty();
    }

    @Test
    void 改草稿_条件和取值加起来太多存不下的报3969() {
        List<UploadRuleCondition> huge = new ArrayList<>();
        String[] values = new String[UploadRuleConditions.MAX_VALUES];
        for (int i = 0; i < values.length; i++) {
            values[i] = "仓".repeat(60) + String.format("%04d", i);
        }
        huge.add(new UploadRuleCondition(UploadRuleMode.INCLUDE, UploadRuleDim.WAREHOUSE, UploadRuleOp.IN,
                List.of(values)));
        huge.add(new UploadRuleCondition(UploadRuleMode.EXCLUDE, UploadRuleDim.WAREHOUSE, UploadRuleOp.IN,
                List.of(values)));

        as(admin(E1), () -> assertErrorMessage(() -> service.putDraft(SALES, huge),
                UploadRuleErrorCode.UPLOAD_RULE_CONDITION_INVALID, "太多了"));
        assertThat(rows()).isZero();

        // 一个条件 200 个取值、每个 64 个汉字以内的存得下
        UploadRuleVersion draft = call(admin(E1), () -> service.putDraft(SALES, huge.subList(0, 1)));
        assertThat(stored(draft.versionId()).conditions().get(0).values()).hasSize(200);
    }

    @Test
    void 主数据核对得了的维度_认不得的取值保存不了_名称用主数据里的_核对不了的维度照存() {
        masterData.put(UploadRuleDim.CATEGORY, Map.of("HRC", "热轧板卷", "CRC", "冷轧板卷"));
        UploadRuleCondition wrongName = new UploadRuleCondition(UploadRuleMode.INCLUDE, UploadRuleDim.CATEGORY,
                UploadRuleOp.IN, List.of("CRC", "HRC"), List.of("页面写的名称", "另一个"));
        UploadRuleCondition unknownProduct = new UploadRuleCondition(UploadRuleMode.EXCLUDE, UploadRuleDim.PRODUCT,
                UploadRuleOp.IN, List.of("77001"), List.of("页面带来的品名"));

        UploadRuleVersion draft = draft(E1, SALES, wrongName, unknownProduct, ONLY_WH01);

        assertThat(draft.conditions().get(0).labels()).containsExactly("冷轧板卷", "热轧板卷");
        assertThat(draft.conditions().get(1)).as("仓库不经过主数据").isEqualTo(ONLY_WH01);
        assertThat(draft.conditions().get(2).labels()).as("品名核对不了，名称用页面带来的").containsExactly("页面带来的品名");

        as(admin(E1), () -> assertErrorMessage(() -> service.putDraft(SALES, List.of(new UploadRuleCondition(
                UploadRuleMode.INCLUDE, UploadRuleDim.CATEGORY, UploadRuleOp.IN, List.of("HRC", "NOPE")))),
                UploadRuleErrorCode.UPLOAD_RULE_CONDITION_INVALID, "“大类”里有平台不认得的取值"));
        assertThat(stored(draft.versionId())).as("没改成的不动草稿").isEqualTo(draft);
    }

    // ------------------------------------------------------------------ 试算

    @Test
    void 保存前必须试算_没试算的报3964_试算以后改了内容的要重新试算() {
        draft(E1, SALES, ONLY_HRC);
        as(admin(E1), () -> assertError(() -> service.save(SALES, Timing.NOW, null, null),
                UploadRuleErrorCode.UPLOAD_RULE_TRIAL_REQUIRED));

        trial(E1, SALES);
        UploadRuleVersion changed = draft(E1, SALES, ONLY_HRC, NO_BIG);
        assertThat(changed.trialed()).isFalse();
        assertThat(stored(changed.versionId()).trialDigest()).as("换了内容，试算的记录清掉").isNull();
        as(admin(E1), () -> assertError(() -> service.save(SALES, Timing.NEXT_DAY, null, null),
                UploadRuleErrorCode.UPLOAD_RULE_TRIAL_REQUIRED));
        assertThat(stored(changed.versionId()).status()).isEqualTo(UploadRuleStatus.DRAFT);
        assertThat(queries.effectiveAt(E1, SALES, null)).isEmpty();

        trial(E1, SALES);
        assertThat(save(E1, SALES, Timing.NOW, null).status()).isEqualTo(UploadRuleStatus.ACTIVE);
    }

    @Test
    void 试算_没有草稿报3961_来源没接上时写明现在算不了_不拿零充数_照样记试算过() {
        as(admin(E1), () -> assertError(() -> service.trial(SALES), UploadRuleErrorCode.UPLOAD_RULE_DRAFT_NOT_FOUND));
        saveNow(E1, SALES, ONLY_HRC, ONLY_WH01);
        UploadRuleVersion draft = draft(E1, SALES, ONLY_HRC, NO_BIG);
        audit.clear();

        UploadRuleTrial trial = trial(E1, SALES);

        assertThat(trial.dataType()).isEqualTo(SALES);
        assertThat(trial.conditions()).containsExactly(ONLY_HRC, NO_BIG);
        assertThat(trial.added()).containsExactly(NO_BIG);
        assertThat(trial.removed()).containsExactly(ONLY_WH01);
        assertThat(trial.trialedAt()).isEqualTo(now());
        assertThat(trial.impact().available()).isFalse();
        assertThat(trial.impact().unavailableReason()).isEqualTo("NO_DATA_SOURCE");
        assertThat(trial.impact().numbers()).as("算不了就没有数，不是 0").isNull();
        assertThat(trial.impact().lookbackDays()).isEqualTo(7);
        assertThat(trial.impact().from()).isEqualTo(LocalDate.of(2026, 11, 24));
        assertThat(trial.impact().to()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(trial.noData().hidden()).isFalse();
        assertThat(trial.noData().available()).isFalse();
        assertThat(trial.noData().unavailableReason()).isEqualTo("NO_DATA_SOURCE");
        assertThat(trial.noData().numbers()).isNull();
        assertThat(trial.noData().windowDays()).isEqualTo(30);
        assertThat(trial.noData().from()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(trial.noData().to()).isEqualTo(LocalDate.of(2026, 11, 30));

        UploadRuleVersion row = stored(draft.versionId());
        assertThat(row.trialed()).isTrue();
        assertThat(row.trialedAt()).isEqualTo(now());
        assertThat(row.status()).isEqualTo(UploadRuleStatus.DRAFT);
        assertThat(audit.rows()).as("试算不改规则，不留痕").isEmpty();
    }

    @Test
    void 试算_来源接上以后把数原样带出来_回看天数取平台参数_另一种数据类型按它现在执行的规则算() {
        saveNow(E1, INVENTORY, ONLY_WH01);
        draft(E1, SALES, ONLY_HRC);
        lookbackDays.set(3);
        UploadRuleTrialSource.Impact impact = new UploadRuleTrialSource.Impact(
                List.of(new UploadRuleTrialSource.SteelItem("热轧板卷", "热轧卷板", 120, new BigDecimal("3400.5"), 0,
                        BigDecimal.ZERO)),
                List.of(new UploadRuleTrialSource.QuantityItem("紧固件", "螺栓", "件", 40, new BigDecimal("8000"), 40,
                        new BigDecimal("8000"))));
        UploadRuleTrialSource.NoDataDays days = new UploadRuleTrialSource.NoDataDays(4, 0, 0, 22, 0);
        List<Object> asked = new ArrayList<>();
        trialSource.set(new UploadRuleTrialSource() {
            @Override
            public Optional<Impact> impact(long enterpriseId, UploadRuleDataType dataType,
                    List<UploadRuleCondition> proposed, LocalDate from, LocalDate to) {
                asked.add(List.of(enterpriseId, dataType, proposed, from, to));
                return Optional.of(impact);
            }

            @Override
            public Optional<NoDataDays> noDataDays(long enterpriseId, List<UploadRuleCondition> salesRule,
                    List<UploadRuleCondition> inventoryRule, LocalDate from, LocalDate to) {
                asked.add(List.of(enterpriseId, salesRule, inventoryRule, from, to));
                return Optional.of(days);
            }
        });

        UploadRuleTrial trial = trial(E1, SALES);

        assertThat(trial.impact().available()).isTrue();
        assertThat(trial.impact().unavailableReason()).isNull();
        assertThat(trial.impact().numbers()).isEqualTo(impact);
        assertThat(trial.impact().numbers().steel().get(0).droppedRows()).as("算出来是 0 就是 0").isZero();
        assertThat(trial.impact().lookbackDays()).isEqualTo(3);
        assertThat(trial.impact().from()).isEqualTo(LocalDate.of(2026, 11, 28));
        assertThat(trial.noData().available()).isTrue();
        assertThat(trial.noData().numbers()).isEqualTo(days);
        assertThat(asked).containsExactly(
                List.of(E1, SALES, List.of(ONLY_HRC), LocalDate.of(2026, 11, 28), LocalDate.of(2026, 11, 30)),
                List.of(E1, List.of(ONLY_HRC), List.of(ONLY_WH01), LocalDate.of(2026, 11, 1),
                        LocalDate.of(2026, 11, 30)));

        // 试算库存规则时：销售按现在执行的（还没有，全量），库存按草稿
        draft(E1, INVENTORY, NO_MILL12);
        asked.clear();
        trial(E1, INVENTORY);
        assertThat(asked.get(1)).isEqualTo(List.of(E1, List.of(), List.of(NO_MILL12), LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30)));
    }

    @Test
    void 试算_已标记无库存经营的企业不显示达标影响提示_也不去算() {
        draft(E1, SALES, ONLY_HRC);
        noInventory.set(true);
        trialSource.set(new UploadRuleTrialSource() {
            @Override
            public Optional<Impact> impact(long enterpriseId, UploadRuleDataType dataType,
                    List<UploadRuleCondition> proposed, LocalDate from, LocalDate to) {
                return Optional.of(new Impact(List.of(), List.of()));
            }

            @Override
            public Optional<NoDataDays> noDataDays(long enterpriseId, List<UploadRuleCondition> salesRule,
                    List<UploadRuleCondition> inventoryRule, LocalDate from, LocalDate to) {
                throw new AssertionError("不该来算");
            }
        });

        UploadRuleTrial trial = trial(E1, SALES);

        assertThat(trial.noData().hidden()).isTrue();
        assertThat(trial.noData().available()).isFalse();
        assertThat(trial.noData().unavailableReason()).isNull();
        assertThat(trial.noData().numbers()).isNull();
        assertThat(trial.impact().available()).isTrue();
    }

    @Test
    void 试算的这一会儿草稿被别人改了_报3963_不记试算过() {
        UploadRuleVersion draft = draft(E1, SALES, ONLY_HRC);
        trialSource.set(new UploadRuleTrialSource() {
            @Override
            public Optional<Impact> impact(long enterpriseId, UploadRuleDataType dataType,
                    List<UploadRuleCondition> proposed, LocalDate from, LocalDate to) {
                // 算的这一会儿别人把草稿换了
                draft(E1, SALES, NO_BIG);
                return Optional.empty();
            }

            @Override
            public Optional<NoDataDays> noDataDays(long enterpriseId, List<UploadRuleCondition> salesRule,
                    List<UploadRuleCondition> inventoryRule, LocalDate from, LocalDate to) {
                return Optional.empty();
            }
        });

        assertThat(catchThrowable(() -> trial(E1, SALES))).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(UploadRuleErrorCode.UPLOAD_RULE_CONFLICT));
        assertThat(stored(draft.versionId()).trialed()).isFalse();
        assertThat(stored(draft.versionId()).conditions()).containsExactly(NO_BIG);
    }

    // ------------------------------------------------------------------ 保存

    @Test
    void 保存并立即生效_第一个版本是v1_变更摘要_保存人_留痕_听的一方知道是第一次() {
        UploadRuleVersion draft = draft(E1, SALES, ONLY_HRC, NO_BIG);
        trial(E1, SALES);
        clock.advance(Duration.ofMinutes(3));
        audit.clear();

        UploadRuleVersion saved = call(downstream(E1, Role.DN_DATA),
                () -> service.save(SALES, Timing.NOW, null, "  先只报热轧  "));

        UploadRuleVersion row = stored(draft.versionId());
        assertThat(row).isEqualTo(saved);
        assertThat(row.versionId()).as("草稿那一行变成了版本").isEqualTo(draft.versionId());
        assertThat(row.versionNo()).isEqualTo(1);
        assertThat(row.status()).isEqualTo(UploadRuleStatus.ACTIVE);
        assertThat(row.effectiveAt()).isEqualTo(NOW.plusMinutes(3));
        assertThat(row.activatedAt()).isEqualTo(NOW.plusMinutes(3));
        assertThat(row.retiredAt()).isNull();
        assertThat(row.changeSummary()).isEqualTo("首次设置：只上传：大类 属于 热轧板卷；排除：单笔吨位 大于 500 吨");
        assertThat(row.changeNote()).isEqualTo("先只报热轧");
        assertThat(row.editedBy()).isEqualTo(downstream(E1, Role.DN_DATA).userId());
        assertThat(row.editedByRole()).isEqualTo("DN_DATA");
        assertThat(row.editedAt()).isEqualTo(NOW.plusMinutes(3));
        assertThat(row.conditions()).containsExactly(ONLY_HRC, NO_BIG);
        assertThat(openMarker(row.versionId())).as("定下来了，腾出“没定下来的”那个位置").isNull();
        assertThat(heard).containsExactly(E1 + "/SALES/true");

        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.UPLOAD_RULE_CHANGE);
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(rows.get(0).event().summary()).isEqualTo("保存上传条件规则（销售）的新版本，立即生效");
        assertThat(captured.last().before()).containsEntry("条件", "全量上传");
        assertThat(captured.last().after()).containsEntry("状态", "ACTIVE").containsEntry("版本号", "1")
                .containsEntry("生效时间", "2026-12-01 10:03:00");

        Overview overview = overview(E1, SALES);
        assertThat(overview.effective().version()).isEqualTo(row);
        assertThat(overview.effective().status()).isEqualTo(UploadRuleStatus.ACTIVE);
        assertThat(overview.effective().canRollback()).isFalse();
        assertThat(overview.draft()).isNull();
        assertThat(overview.pending()).isNull();
        assertThat(queries.effectiveAt(E1, SALES, null)).contains(row);
        assertThat(queries.effectiveAt(E1, SALES, NOW.plusMinutes(3).minusNanos(1_000_000)))
                .as("生效以前的那一刻还没有规则").isEmpty();
    }

    @Test
    void 再保存一个立即生效的版本_原来的那个成了已失效_版本号往上排_摘要写改了什么() {
        UploadRuleVersion v1 = saveNow(E1, SALES, ONLY_HRC, ONLY_WH01);
        UploadRuleVersion v2 = saveNow(E1, SALES, ONLY_HRC, NO_BIG);

        assertThat(v2.versionNo()).isEqualTo(2);
        assertThat(v2.versionId()).isNotEqualTo(v1.versionId());
        assertThat(v2.changeSummary()).isEqualTo("新增排除“单笔吨位 大于 500 吨”；移除只上传“仓库 属于 WH01”");
        UploadRuleVersion old = stored(v1.versionId());
        assertThat(old.status()).isEqualTo(UploadRuleStatus.RETIRED);
        assertThat(old.retiredAt()).isEqualTo(v2.effectiveAt());
        assertThat(old.conditions()).as("旧版本的内容不动").containsExactly(ONLY_HRC, ONLY_WH01);
        assertThat(heard).containsExactly(E1 + "/SALES/true", E1 + "/SALES/false");
        assertThat(db.admin().queryForObject("SELECT COUNT(version_id) FROM " + db.table()
                + " WHERE enterprise_id = ? AND data_type = 'SALES' AND status = 'ACTIVE'", Long.class, E1))
                .as("同一企业同一数据类型同时只有一个版本生效").isEqualTo(1);
        assertThat(captured.last().before()).containsEntry("版本号", "1").containsEntry("状态", "ACTIVE");
        assertThat(captured.last().after()).containsEntry("版本号", "2");

        // 某一刻执行的是哪个版本：按生效时间
        assertThat(queries.effectiveAt(E1, SALES, v1.effectiveAt()).orElseThrow().versionNo()).isEqualTo(1);
        assertThat(queries.effectiveAt(E1, SALES, v2.effectiveAt().minusNanos(1_000_000)).orElseThrow().versionNo())
                .isEqualTo(1);
        assertThat(queries.effectiveAt(E1, SALES, v2.effectiveAt()).orElseThrow().versionNo()).isEqualTo(2);
        assertThat(queries.effectiveAt(E1, SALES, null).orElseThrow().versionNo()).isEqualTo(2);
    }

    @Test
    void 和现在执行的规则一模一样的草稿不能保存_条件先后不一样也算一样_从没设过规则的可以把全量上传存成第一个版本() {
        UploadRuleVersion v1 = call(admin(E1), () -> {
            service.putDraft(SALES, List.of());
            service.trial(SALES);
            return service.save(SALES, Timing.NOW, null, null);
        });
        assertThat(v1.versionNo()).isEqualTo(1);
        assertThat(v1.conditions()).isEmpty();
        assertThat(v1.changeSummary()).isEqualTo("首次设置：全量上传");
        clock.advance(Duration.ofMinutes(1));

        // 再存一份全量上传：没有修改
        draft(E1, SALES);
        trial(E1, SALES);
        as(admin(E1), () -> assertErrorMessage(() -> service.save(SALES, Timing.NOW, null, null),
                UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID, "规则没有修改，无需保存"));

        saveNow(E1, SALES, ONLY_HRC, ONLY_WH01);
        draft(E1, SALES, ONLY_WH01, ONLY_HRC);
        trial(E1, SALES);
        as(admin(E1), () -> assertErrorMessage(() -> service.save(SALES, Timing.NEXT_DAY, null, null),
                UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID, "规则没有修改，无需保存"));
        assertThat(queries.effectiveAt(E1, SALES, null).orElseThrow().versionNo()).isEqualTo(2);
        assertThat(overview(E1, SALES).draft().status()).isEqualTo(UploadRuleStatus.DRAFT);
    }

    @Test
    void 指定生效时间_明天零点_指定的时刻_保存以后是待生效_现在执行的还是原来的() {
        UploadRuleVersion v1 = saveNow(E1, SALES, ONLY_HRC);
        draft(E1, SALES, ONLY_HRC, NO_BIG);
        trial(E1, SALES);
        audit.clear();

        UploadRuleVersion pending = save(E1, SALES, Timing.NEXT_DAY, null);

        assertThat(pending.versionNo()).isEqualTo(2);
        assertThat(pending.status()).isEqualTo(UploadRuleStatus.PENDING);
        assertThat(pending.effectiveAt()).isEqualTo(LocalDateTime.of(2026, 12, 2, 0, 0));
        assertThat(pending.activatedAt()).isNull();
        assertThat(stored(pending.versionId())).isEqualTo(pending);
        assertThat(openMarker(pending.versionId())).isEqualTo(1);
        assertThat(stored(v1.versionId()).status()).as("原来的还在生效").isEqualTo(UploadRuleStatus.ACTIVE);
        assertThat(audit.of(AuditAction.UPLOAD_RULE_CHANGE).get(0).event().summary())
                .isEqualTo("保存上传条件规则（销售）的新版本，到时间生效");

        Overview overview = overview(E1, SALES);
        assertThat(overview.effective().version().versionNo()).isEqualTo(1);
        assertThat(overview.pending().version()).isEqualTo(pending);
        assertThat(overview.pending().status()).isEqualTo(UploadRuleStatus.PENDING);
        assertThat(overview.pending().cancellable()).isTrue();
        assertThat(overview.draft()).isNull();
        assertThat(queries.effectiveAt(E1, SALES, null).orElseThrow().versionNo()).isEqualTo(1);

        // 另一种数据类型：指定到某个时刻
        UploadRuleVersion inventory = saveAt(E1, INVENTORY, LocalDateTime.of(2026, 12, 5, 8, 30), ONLY_WH01);
        assertThat(inventory.versionNo()).isEqualTo(1);
        assertThat(inventory.status()).isEqualTo(UploadRuleStatus.PENDING);
        assertThat(inventory.effectiveAt()).isEqualTo(LocalDateTime.of(2026, 12, 5, 8, 30));
        assertThat(queries.effectiveAt(E1, INVENTORY, null)).isEmpty();
        assertThat(queries.effectiveAt(E1, INVENTORY, LocalDateTime.of(2026, 12, 5, 8, 30))).contains(inventory);
    }

    @Test
    void 生效时间不对的报3967_填得不对的报3968() {
        draft(E1, SALES, ONLY_HRC);
        trial(E1, SALES);
        as(admin(E1), () -> {
            assertError(() -> service.save(SALES, Timing.AT, now(), null),
                    UploadRuleErrorCode.UPLOAD_RULE_EFFECTIVE_TIME_INVALID);
            assertError(() -> service.save(SALES, Timing.AT, now().minusDays(1), null),
                    UploadRuleErrorCode.UPLOAD_RULE_EFFECTIVE_TIME_INVALID);
            assertError(() -> service.save(SALES, Timing.AT, now().plusDays(365).plusSeconds(1), null),
                    UploadRuleErrorCode.UPLOAD_RULE_EFFECTIVE_TIME_INVALID);
            assertError(() -> service.save(SALES, Timing.AT, null, null),
                    UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID);
            assertError(() -> service.save(SALES, Timing.NOW, now().plusDays(1), null),
                    UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID);
            assertError(() -> service.save(SALES, null, null, null), UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID);
            assertError(() -> service.save(null, Timing.NOW, null, null),
                    UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID);
            assertError(() -> service.save(SALES, Timing.NOW, null, "说".repeat(201)),
                    UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID);
            assertError(() -> service.save(INVENTORY, Timing.NOW, null, null),
                    UploadRuleErrorCode.UPLOAD_RULE_DRAFT_NOT_FOUND);
        });
        assertThat(overview(E1, SALES).draft().status()).isEqualTo(UploadRuleStatus.DRAFT);
        assertThat(heard).isEmpty();

        // 正好一年以后、说明正好 200 个字的可以
        UploadRuleVersion saved = call(admin(E1),
                () -> service.save(SALES, Timing.AT, now().plusDays(365), "说".repeat(200)));
        assertThat(saved.status()).isEqualTo(UploadRuleStatus.PENDING);
        assertThat(stored(saved.versionId()).changeNote()).hasSize(200);
    }

    @Test
    void 同一毫秒里连着保存两个立即生效的版本_第二个报3963_不会有两个版本生效时间一样() {
        draft(E1, SALES, ONLY_HRC);
        trial(E1, SALES);
        save(E1, SALES, Timing.NOW, null);
        UploadRuleVersion second = draft(E1, SALES, NO_BIG);
        trial(E1, SALES);

        as(admin(E1), () -> assertError(() -> service.save(SALES, Timing.NOW, null, null),
                UploadRuleErrorCode.UPLOAD_RULE_CONFLICT));
        assertThat(stored(second.versionId()).status()).isEqualTo(UploadRuleStatus.DRAFT);

        clock.advance(Duration.ofMillis(1));
        assertThat(save(E1, SALES, Timing.NOW, null).versionNo()).isEqualTo(2);
    }

    // ------------------------------------------------------------------ 有待生效的版本时

    @Test
    void 有待生效的版本时_不能改草稿_不能试算_不能保存_不能回滚_报3965() {
        UploadRuleVersion v1 = saveNow(E1, SALES, ONLY_HRC);
        saveNow(E1, SALES, NO_BIG);
        UploadRuleVersion pending = saveAt(E1, SALES, now().plusDays(2), ONLY_WH01);
        audit.clear();

        as(admin(E1), () -> {
            assertError(() -> service.putDraft(SALES, List.of(NO_MILL12)),
                    UploadRuleErrorCode.UPLOAD_RULE_PENDING_EXISTS);
            assertError(() -> service.trial(SALES), UploadRuleErrorCode.UPLOAD_RULE_PENDING_EXISTS);
            assertError(() -> service.save(SALES, Timing.NOW, null, null),
                    UploadRuleErrorCode.UPLOAD_RULE_PENDING_EXISTS);
            assertError(() -> service.rollback(v1.versionId()), UploadRuleErrorCode.UPLOAD_RULE_PENDING_EXISTS);
        });
        assertThat(stored(pending.versionId())).isEqualTo(pending);
        assertThat(rows()).isEqualTo(3);
        assertThat(audit.rows()).isEmpty();
        // 另一种数据类型不受影响
        assertThat(draft(E1, INVENTORY, ONLY_WH01).status()).isEqualTo(UploadRuleStatus.DRAFT);
    }

    // ------------------------------------------------------------------ 取消待生效

    @Test
    void 取消待生效_变回草稿_试算的记录还在_留痕_再保存给新的版本号() {
        saveNow(E1, SALES, ONLY_HRC);
        UploadRuleVersion pending = saveAt(E1, SALES, now().plusDays(2), ONLY_HRC, NO_BIG);
        assertThat(pending.versionNo()).isEqualTo(2);
        clock.advance(Duration.ofHours(1));
        audit.clear();

        UploadRuleVersion cancelled = call(downstream(E1, Role.DN_DATA), () -> service.cancel(pending.versionId()));

        UploadRuleVersion row = stored(pending.versionId());
        assertThat(row).isEqualTo(cancelled);
        assertThat(row.status()).isEqualTo(UploadRuleStatus.DRAFT);
        assertThat(row.effectiveAt()).isNull();
        assertThat(row.trialed()).as("内容没变，不用重新试算").isTrue();
        assertThat(row.conditions()).containsExactly(ONLY_HRC, NO_BIG);
        assertThat(openMarker(row.versionId())).isEqualTo(1);
        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.UPLOAD_RULE_CHANGE);
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(rows.get(0).event().summary()).isEqualTo("取消待生效的上传条件规则（销售）版本");
        assertThat(captured.last().before()).containsEntry("状态", "PENDING").containsEntry("版本号", "2");
        assertThat(captured.last().after()).containsEntry("状态", "DRAFT").doesNotContainKey("版本号")
                .doesNotContainKey("生效时间");

        Overview overview = overview(E1, SALES);
        assertThat(overview.pending()).isNull();
        assertThat(overview.draft().version().versionId()).isEqualTo(pending.versionId());
        assertThat(overview.effective().version().versionNo()).isEqualTo(1);
        assertThat(queries.effectiveAt(E1, SALES, now().plusDays(9)).orElseThrow().versionNo())
                .as("取消了的到时间也不执行").isEqualTo(1);
        assertThat(call(admin(E1), () -> service.page(SALES, null, 20)).items())
                .extracting(view -> view.version().versionNo()).as("版本历史里没有它了").containsExactly(1);

        // 再保存：版本号不重用
        UploadRuleVersion again = save(E1, SALES, Timing.NOW, null);
        assertThat(again.versionId()).isEqualTo(pending.versionId());
        assertThat(again.versionNo()).isEqualTo(3);
        assertThat(again.status()).isEqualTo(UploadRuleStatus.ACTIVE);
    }

    @Test
    void 取消_到了生效时间的报3966_不是待生效的报3962_别家的和没有的报3960() {
        UploadRuleVersion v1 = saveNow(E1, SALES, ONLY_HRC);
        UploadRuleVersion pending = saveAt(E1, SALES, now().plusHours(2), NO_BIG);
        UploadRuleVersion draft = draft(E1, INVENTORY, ONLY_WH01);
        audit.clear();

        as(admin(E1), () -> {
            assertError(() -> service.cancel(v1.versionId()), UploadRuleErrorCode.UPLOAD_RULE_TRANSITION_NOT_ALLOWED);
            assertError(() -> service.cancel(draft.versionId()),
                    UploadRuleErrorCode.UPLOAD_RULE_TRANSITION_NOT_ALLOWED);
            assertError(() -> service.cancel(404L), UploadRuleErrorCode.UPLOAD_RULE_VERSION_NOT_FOUND);
        });
        as(admin(E2), () -> assertError(() -> service.cancel(pending.versionId()),
                UploadRuleErrorCode.UPLOAD_RULE_VERSION_NOT_FOUND));
        at(pending.effectiveAt());
        as(admin(E1), () -> assertError(() -> service.cancel(pending.versionId()),
                UploadRuleErrorCode.UPLOAD_RULE_CANCEL_TOO_LATE));
        assertThat(stored(pending.versionId())).isEqualTo(pending);
        assertThat(audit.rows()).as("状态机、时间不放行的不留痕").isEmpty();
    }

    @Test
    void 取消和到期生效撞上_检查过了以后任务先把它标成了生效中_取消改不成_报3963() {
        saveNow(E1, SALES, ONLY_HRC);
        UploadRuleVersion pending = saveAt(E1, SALES, now().plusHours(2), NO_BIG);
        audit.clear();
        // 取消的事务开始以前：时间到了，任务把它标成了生效中
        beforeTx.set(() -> {
            at(pending.effectiveAt());
            assertThat(activator.activateDue(10)).isEqualTo(1);
        });

        as(admin(E1), () -> assertError(() -> service.cancel(pending.versionId()),
                UploadRuleErrorCode.UPLOAD_RULE_CONFLICT));

        assertThat(stored(pending.versionId()).status()).isEqualTo(UploadRuleStatus.ACTIVE);
        assertThat(audit.of(AuditAction.UPLOAD_RULE_CHANGE)).extracting(InMemoryAuditLogger.Row::outcome)
                .contains(AuditOutcome.FAILURE);
    }

    // ------------------------------------------------------------------ 到时间生效

    @Test
    void 到了生效时间_不等任务_新版本就在执行_页面上看到的状态也跟着时间走() {
        UploadRuleVersion v1 = saveNow(E1, SALES, ONLY_HRC);
        UploadRuleVersion v2 = saveAt(E1, SALES, LocalDateTime.of(2026, 12, 3, 0, 0), NO_BIG);

        at(LocalDateTime.of(2026, 12, 2, 23, 59, 59));
        assertThat(queries.effectiveAt(E1, SALES, null).orElseThrow().versionNo()).isEqualTo(1);
        at(LocalDateTime.of(2026, 12, 3, 0, 0));
        assertThat(queries.effectiveAt(E1, SALES, null).orElseThrow().versionNo()).isEqualTo(2);
        // 库里的状态任务还没来改
        assertThat(stored(v1.versionId()).status()).isEqualTo(UploadRuleStatus.ACTIVE);
        assertThat(stored(v2.versionId()).status()).isEqualTo(UploadRuleStatus.PENDING);

        Overview overview = overview(E1, SALES);
        assertThat(overview.effective().version().versionNo()).isEqualTo(2);
        assertThat(overview.effective().status()).isEqualTo(UploadRuleStatus.ACTIVE);
        assertThat(overview.effective().cancellable()).isFalse();
        assertThat(overview.pending()).isNull();
        List<VersionView> history = call(admin(E1), () -> service.page(SALES, null, 20)).items();
        assertThat(history).extracting(view -> view.version().versionNo()).containsExactly(2, 1);
        assertThat(history).extracting(VersionView::status)
                .containsExactly(UploadRuleStatus.ACTIVE, UploadRuleStatus.RETIRED);
        assertThat(history).extracting(VersionView::canRollback).containsExactly(false, true);
        assertThat(call(admin(E1), () -> service.version(v1.versionId())).status())
                .isEqualTo(UploadRuleStatus.RETIRED);
        assertThat(rows()).isEqualTo(2);
    }

    @Test
    void 到期任务_把待生效的标成生效中_原来生效中的标成已失效_留痕记在系统任务名下_再跑没有可做的() {
        UploadRuleVersion v1 = saveNow(E1, SALES, ONLY_HRC);
        UploadRuleVersion v2 = saveAt(E1, SALES, LocalDateTime.of(2026, 12, 3, 0, 0), NO_BIG);
        audit.clear();
        heard.clear();

        at(LocalDateTime.of(2026, 12, 2, 23, 59));
        assertThat(activator.activateDue(10)).as("还没到时间").isZero();
        at(LocalDateTime.of(2026, 12, 3, 0, 5));
        assertThat(activator.activateDue(10)).isEqualTo(1);

        UploadRuleVersion active = stored(v2.versionId());
        assertThat(active.status()).isEqualTo(UploadRuleStatus.ACTIVE);
        assertThat(active.activatedAt()).isEqualTo(LocalDateTime.of(2026, 12, 3, 0, 5));
        assertThat(active.effectiveAt()).as("生效时间不变").isEqualTo(LocalDateTime.of(2026, 12, 3, 0, 0));
        assertThat(openMarker(v2.versionId())).isNull();
        UploadRuleVersion retired = stored(v1.versionId());
        assertThat(retired.status()).isEqualTo(UploadRuleStatus.RETIRED);
        assertThat(retired.retiredAt()).isEqualTo(LocalDateTime.of(2026, 12, 3, 0, 5));

        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.UPLOAD_RULE_CHANGE);
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(rows.get(0).actor().type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(rows.get(0).actor().name()).isEqualTo("upload-rule-activate");
        assertThat(rows.get(0).actor().enterpriseId()).isEqualTo(E1);
        assertThat(rows.get(0).event().targetEnterpriseId()).isEqualTo(E1);
        assertThat(rows.get(0).event().summary()).isEqualTo("上传条件规则（销售）的新版本到生效时间，已生效");
        assertThat(captured.last().before()).containsEntry("状态", "PENDING");
        assertThat(captured.last().after()).containsEntry("状态", "ACTIVE").containsEntry("版本号", "2");
        assertThat(heard).as("到期生效不是保存").isEmpty();

        assertThat(activator.activateDue(10)).isZero();
        assertThat(audit.of(AuditAction.UPLOAD_RULE_CHANGE)).hasSize(2);
        // 现在可以接着改了
        assertThat(draft(E1, SALES, ONLY_WH01).status()).isEqualTo(UploadRuleStatus.DRAFT);
    }

    @Test
    void 到期任务_先到期的先处理_一次只处理limit个_第一次设规则的企业没有要标成已失效的() {
        saveAt(E1, SALES, now().plusHours(3), ONLY_HRC);
        saveAt(E1, INVENTORY, now().plusHours(1), ONLY_WH01);
        saveAt(E2, SALES, now().plusHours(2), NO_BIG);
        at(NOW.plusDays(1));

        assertThat(activator.activateDue(1)).isEqualTo(1);
        assertThat(store.open(E1, INVENTORY)).isEmpty();
        assertThat(store.open(E1, SALES)).isPresent();
        assertThat(activator.activateDue(10)).isEqualTo(2);
        assertThat(db.admin().queryForObject("SELECT COUNT(version_id) FROM " + db.table()
                + " WHERE status = 'ACTIVE'", Long.class)).isEqualTo(3);
        assertThat(db.admin().queryForObject("SELECT COUNT(version_id) FROM " + db.table()
                + " WHERE status = 'RETIRED'", Long.class)).isZero();
    }

    @Test
    void 任务还没跑_企业自己来改规则_先把到期的标掉再改_留痕记在系统任务名下() {
        UploadRuleVersion v1 = saveNow(E1, SALES, ONLY_HRC);
        UploadRuleVersion v2 = saveAt(E1, SALES, now().plusHours(2), NO_BIG);
        at(v2.effectiveAt().plusMinutes(10));
        audit.clear();

        UploadRuleVersion draft = draft(E1, SALES, ONLY_WH01);

        assertThat(draft.versionId()).isNotEqualTo(v2.versionId());
        assertThat(stored(v2.versionId()).status()).isEqualTo(UploadRuleStatus.ACTIVE);
        assertThat(stored(v1.versionId()).status()).isEqualTo(UploadRuleStatus.RETIRED);
        List<InMemoryAuditLogger.Row> started = audit.of(AuditAction.UPLOAD_RULE_CHANGE).stream()
                .filter(row -> row.outcome() == AuditOutcome.STARTED).toList();
        assertThat(started).extracting(row -> row.actor().type())
                .containsExactly(AuditActorType.SYSTEM, AuditActorType.USER);
        assertThat(AuditActors.current()).as("替系统做完以后身份还回去了").isEmpty();
        // 新草稿的增减是相对 v2 算的
        assertThat(overview(E1, SALES).draftRemoved()).containsExactly(NO_BIG);
        trial(E1, SALES);
        assertThat(save(E1, SALES, Timing.NOW, null).versionNo()).isEqualTo(3);
    }

    @Test
    void 到期生效和取消撞上_任务拿着取消以前读到的去改_改不成_留痕里记失败() {
        saveNow(E1, SALES, ONLY_HRC);
        UploadRuleVersion pending = saveAt(E1, SALES, now().plusHours(2), NO_BIG);
        UploadRuleVersion stale = stored(pending.versionId());
        as(admin(E1), () -> service.cancel(pending.versionId()));
        at(pending.effectiveAt());
        audit.clear();

        AuditActors.runAs(AuditActor.systemOnBehalfOf(E1, UploadRuleActivator.TASK),
                () -> assertError(() -> activator.activate(stale), UploadRuleErrorCode.UPLOAD_RULE_CONFLICT));
        assertThat(stored(pending.versionId()).status()).isEqualTo(UploadRuleStatus.DRAFT);
        assertThat(audit.of(AuditAction.UPLOAD_RULE_CHANGE)).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.FAILURE);
        assertThat(queries.effectiveAt(E1, SALES, null).orElseThrow().versionNo()).isEqualTo(1);
    }

    @Test
    void 还没到生效时间_任务硬要标成生效中_带条件的更新改不成() {
        saveNow(E1, SALES, ONLY_HRC);
        UploadRuleVersion pending = saveAt(E1, SALES, now().plusHours(2), NO_BIG);

        AuditActors.runAs(AuditActor.systemOnBehalfOf(E1, UploadRuleActivator.TASK),
                () -> assertError(() -> activator.activate(pending), UploadRuleErrorCode.UPLOAD_RULE_CONFLICT));
        assertThat(stored(pending.versionId())).isEqualTo(pending);
        assertThat(queries.effectiveAt(E1, SALES, null).orElseThrow().versionNo()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ 回滚

    @Test
    void 回滚_拿历史版本的内容生成草稿_旧版本不动_试算保存以后是新版本_摘要写明回滚到哪个版本() {
        UploadRuleVersion v1 = saveNow(E1, SALES, ONLY_HRC, ONLY_WH01);
        UploadRuleVersion v2 = saveNow(E1, SALES, ONLY_HRC, NO_BIG);
        UploadRuleVersion v1Before = stored(v1.versionId());
        audit.clear();

        UploadRuleVersion draft = call(downstream(E1, Role.DN_DATA), () -> service.rollback(v1.versionId()));

        assertThat(draft.versionId()).isNotIn(v1.versionId(), v2.versionId());
        assertThat(draft.status()).isEqualTo(UploadRuleStatus.DRAFT);
        assertThat(draft.conditions()).containsExactly(ONLY_HRC, ONLY_WH01);
        assertThat(draft.rollbackOfVersionNo()).isEqualTo(1);
        assertThat(draft.trialed()).as("回滚出来的草稿也要先试算").isFalse();
        assertThat(stored(draft.versionId())).isEqualTo(draft);
        assertThat(stored(v1.versionId())).as("旧版本不动").isEqualTo(v1Before);
        assertThat(queries.effectiveAt(E1, SALES, null).orElseThrow().versionNo()).isEqualTo(2);
        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.UPLOAD_RULE_CHANGE);
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(rows.get(0).event().summary()).isEqualTo("回滚上传条件规则（销售）到 v1，生成草稿");
        assertThat(captured.last().after()).containsEntry("回滚自版本", "1");
        as(admin(E1), () -> assertError(() -> service.save(SALES, Timing.NOW, null, null),
                UploadRuleErrorCode.UPLOAD_RULE_TRIAL_REQUIRED));

        UploadRuleTrial trial = trial(E1, SALES);
        assertThat(trial.added()).containsExactly(ONLY_WH01);
        assertThat(trial.removed()).containsExactly(NO_BIG);
        UploadRuleVersion v3 = save(E1, SALES, Timing.NOW, null);

        assertThat(v3.versionNo()).isEqualTo(3);
        assertThat(v3.rollbackOfVersionNo()).isEqualTo(1);
        assertThat(v3.changeSummary()).isEqualTo("回滚到 v1：新增只上传“仓库 属于 WH01”；移除排除“单笔吨位 大于 500 吨”");
        assertThat(stored(v1.versionId())).isEqualTo(v1Before);
        assertThat(stored(v2.versionId()).status()).isEqualTo(UploadRuleStatus.RETIRED);
        assertThat(queries.effectiveAt(E1, SALES, null).orElseThrow().conditions())
                .containsExactly(ONLY_HRC, ONLY_WH01);
    }

    @Test
    void 回滚_已有草稿就换掉_回滚以后又手改了的不再算回滚() {
        UploadRuleVersion v1 = saveNow(E1, SALES, ONLY_HRC);
        saveNow(E1, SALES, NO_BIG);
        UploadRuleVersion draft = draft(E1, SALES, ONLY_WH01);
        trial(E1, SALES);

        UploadRuleVersion rolled = call(admin(E1), () -> service.rollback(v1.versionId()));

        assertThat(rolled.versionId()).isEqualTo(draft.versionId());
        assertThat(rows()).isEqualTo(3);
        assertThat(stored(draft.versionId()).conditions()).containsExactly(ONLY_HRC);
        assertThat(stored(draft.versionId()).trialed()).isFalse();
        assertThat(stored(draft.versionId()).rollbackOfVersionNo()).isEqualTo(1);

        UploadRuleVersion edited = draft(E1, SALES, ONLY_HRC, NO_MILL12);
        assertThat(edited.rollbackOfVersionNo()).isNull();
        assertThat(stored(draft.versionId()).rollbackOfVersionNo()).isNull();
    }

    @Test
    void 回滚_只有已失效的版本能回滚_生效中的_待生效的_草稿都报3962_别家的报3960() {
        UploadRuleVersion v1 = saveNow(E1, SALES, ONLY_HRC);
        UploadRuleVersion v2 = saveNow(E1, SALES, NO_BIG);
        UploadRuleVersion inventoryDraft = draft(E1, INVENTORY, ONLY_WH01);
        UploadRuleVersion otherPending = saveAt(E2, SALES, now().plusDays(1), ONLY_HRC);
        audit.clear();

        as(admin(E1), () -> {
            assertError(() -> service.rollback(v2.versionId()),
                    UploadRuleErrorCode.UPLOAD_RULE_TRANSITION_NOT_ALLOWED);
            assertError(() -> service.rollback(inventoryDraft.versionId()),
                    UploadRuleErrorCode.UPLOAD_RULE_TRANSITION_NOT_ALLOWED);
            assertError(() -> service.rollback(otherPending.versionId()),
                    UploadRuleErrorCode.UPLOAD_RULE_VERSION_NOT_FOUND);
            assertError(() -> service.rollback(404L), UploadRuleErrorCode.UPLOAD_RULE_VERSION_NOT_FOUND);
        });
        as(admin(E2), () -> {
            assertError(() -> service.rollback(otherPending.versionId()),
                    UploadRuleErrorCode.UPLOAD_RULE_TRANSITION_NOT_ALLOWED);
            assertError(() -> service.rollback(v1.versionId()), UploadRuleErrorCode.UPLOAD_RULE_VERSION_NOT_FOUND);
        });
        assertThat(audit.rows()).isEmpty();
        assertThat(rows()).isEqualTo(4);
    }

    // ------------------------------------------------------------------ 权限、隔离

    @Test
    void 企业管理员和数据管理员能改_接口对接员只能看_只读成员和别的端的人进不来() {
        UploadRuleVersion v1 = saveNow(E1, SALES, ONLY_HRC);
        saveNow(E1, SALES, NO_BIG);
        UploadRuleVersion pending = saveAt(E1, INVENTORY, now().plusDays(1), ONLY_WH01);
        long before = rows();
        as(downstream(E1, Role.DN_INTEGRATOR), () -> {
            assertThat(service.overview(SALES).effective().version().versionNo()).isEqualTo(2);
            assertThat(service.dimensions(SALES).dims()).isNotEmpty();
            assertThat(service.page(SALES, null, 20).items()).hasSize(2);
            assertThat(service.version(v1.versionId()).version().versionNo()).isEqualTo(1);
            assertError(() -> service.putDraft(SALES, List.of()), CommonErrorCode.FORBIDDEN);
            assertError(() -> service.trial(SALES), CommonErrorCode.FORBIDDEN);
            assertError(() -> service.save(SALES, Timing.NOW, null, null), CommonErrorCode.FORBIDDEN);
            assertError(() -> service.cancel(pending.versionId()), CommonErrorCode.FORBIDDEN);
            assertError(() -> service.rollback(v1.versionId()), CommonErrorCode.FORBIDDEN);
        });
        CurrentUser upstream = new CurrentUser(9_655_901L, E1, PortalSide.UPSTREAM, Set.of(Role.UP_ADMIN.code()),
                "up-admin", "厂家管理员");
        for (CurrentUser nobody : List.of(downstream(E1, Role.DN_READONLY), operator(9_655_902L), upstream)) {
            as(nobody, () -> {
                assertError(() -> service.overview(SALES), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.dimensions(SALES), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.page(SALES, null, 20), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.version(v1.versionId()), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.putDraft(SALES, List.of()), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.trial(SALES), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.save(SALES, Timing.NOW, null, null), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.cancel(pending.versionId()), CommonErrorCode.FORBIDDEN);
                assertError(() -> service.rollback(v1.versionId()), CommonErrorCode.FORBIDDEN);
            });
        }
        assertError(() -> service.overview(SALES), CommonErrorCode.UNAUTHENTICATED);
        assertError(() -> service.putDraft(SALES, List.of()), CommonErrorCode.UNAUTHENTICATED);
        assertThat(rows()).isEqualTo(before);
        assertThat(stored(pending.versionId())).isEqualTo(pending);
        // 数据管理员什么都能做
        as(downstream(E1, Role.DN_DATA), () -> {
            assertThat(service.cancel(pending.versionId()).status()).isEqualTo(UploadRuleStatus.DRAFT);
            assertThat(service.rollback(v1.versionId()).status()).isEqualTo(UploadRuleStatus.DRAFT);
            service.trial(SALES);
            assertThat(service.save(SALES, Timing.NOW, null, null).versionNo()).isEqualTo(3);
        });
    }

    @Test
    void 销售和库存各一套_各有各的版本号_别家企业的看不到也动不了() {
        UploadRuleVersion sales = saveNow(E1, SALES, ONLY_HRC);
        UploadRuleVersion inventory = saveNow(E1, INVENTORY, ONLY_WH01);
        UploadRuleVersion other = saveNow(E2, SALES, NO_BIG);

        assertThat(sales.versionNo()).isEqualTo(1);
        assertThat(inventory.versionNo()).isEqualTo(1);
        assertThat(other.versionNo()).isEqualTo(1);
        assertThat(overview(E1, SALES).effective().version()).isEqualTo(sales);
        assertThat(overview(E1, INVENTORY).effective().version()).isEqualTo(inventory);
        assertThat(overview(E2, SALES).effective().version()).isEqualTo(other);
        assertThat(overview(E2, INVENTORY).effective()).isNull();
        assertThat(call(admin(E2), () -> service.page(SALES, null, 20)).items())
                .extracting(view -> view.version().versionId()).containsExactly(other.versionId());
        as(admin(E2), () -> assertError(() -> service.version(sales.versionId()),
                UploadRuleErrorCode.UPLOAD_RULE_VERSION_NOT_FOUND));
        assertThat(queries.effectiveAt(E2, SALES, null).orElseThrow().conditions()).containsExactly(NO_BIG);
        assertThat(queries.effectiveAt(E2, INVENTORY, null)).isEmpty();
        assertThat(heard).containsExactly(E1 + "/SALES/true", E1 + "/INVENTORY/true", E2 + "/SALES/true");
    }

    // ------------------------------------------------------------------ 能用哪些条件

    @Test
    void 能用的条件_销售十八个_库存十四个_只经营非钢材的企业没有规格条件和单笔吨位() {
        assertThat(call(admin(E1), () -> service.dimensions(SALES)).dims()).containsExactly(UploadRuleDim.values());
        assertThat(call(admin(E1), () -> service.dimensions(INVENTORY)).dims()).hasSize(14)
                .doesNotContain(UploadRuleDim.DEST_REGION, UploadRuleDim.CUSTOMER_TYPE, UploadRuleDim.LINE_WEIGHT,
                        UploadRuleDim.LINE_QUANTITY);
        assertThat(call(admin(E1), () -> service.dimensions(SALES)).nonSteelOnly()).isFalse();

        nonSteelOnly.set(true);
        UploadRuleService.Dimensions dims = call(admin(E1), () -> service.dimensions(SALES));
        assertThat(dims.nonSteelOnly()).isTrue();
        assertThat(dims.dims()).containsExactly(UploadRuleDim.CATEGORY, UploadRuleDim.PRODUCT, UploadRuleDim.MATERIAL,
                UploadRuleDim.MILL, UploadRuleDim.WAREHOUSE, UploadRuleDim.WAREHOUSE_REGION, UploadRuleDim.DEST_REGION,
                UploadRuleDim.CUSTOMER_TYPE, UploadRuleDim.BIZ_DATE_FROM, UploadRuleDim.LINE_QUANTITY,
                UploadRuleDim.MEASURE_TYPE);
        as(admin(E1), () -> assertError(() -> service.dimensions(null),
                UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID));
    }

    // ------------------------------------------------------------------ 版本历史

    @Test
    void 版本历史_版本号大的在前_键集翻页_页大小不对的报3968() {
        for (int i = 1; i <= 5; i++) {
            saveNow(E1, SALES, new UploadRuleCondition(UploadRuleMode.EXCLUDE, UploadRuleDim.LINE_WEIGHT,
                    UploadRuleOp.GT, List.of(Integer.toString(100 * i))));
        }
        saveAt(E1, SALES, now().plusDays(1), ONLY_HRC);
        saveNow(E1, INVENTORY, ONLY_WH01);

        KeysetPage<VersionView> first = call(admin(E1), () -> service.page(SALES, null, 4));
        assertThat(first.items()).extracting(view -> view.version().versionNo()).containsExactly(6, 5, 4, 3);
        assertThat(first.items()).extracting(VersionView::status).containsExactly(UploadRuleStatus.PENDING,
                UploadRuleStatus.ACTIVE, UploadRuleStatus.RETIRED, UploadRuleStatus.RETIRED);
        assertThat(first.items()).extracting(VersionView::cancellable).containsExactly(true, false, false, false);
        assertThat(first.items()).extracting(VersionView::canRollback).containsExactly(false, false, true, true);
        assertThat(first.hasMore()).isTrue();
        KeysetPage<VersionView> second = call(admin(E1), () -> service.page(SALES, first.nextCursor(), 4));
        assertThat(second.items()).extracting(view -> view.version().versionNo()).containsExactly(2, 1);
        assertThat(second.hasMore()).isFalse();
        assertThat(second.items().get(1).version().changeSummary()).isEqualTo("首次设置：排除：单笔吨位 大于 100 吨");

        as(admin(E1), () -> {
            assertError(() -> service.page(SALES, null, 0), UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID);
            assertError(() -> service.page(SALES, null, 101), UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID);
            assertError(() -> service.page(null, null, 20), UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID);
        });
    }

    // ------------------------------------------------------------------ 过滤

    @Test
    void 过滤_用平台收到数据那一刻执行的版本_被过滤的只计数_留下的顺序不变() {
        UploadRuleVersion v1 = saveNow(E1, SALES, ONLY_HRC, NO_BIG);
        UploadRuleVersion v2 = saveAt(E1, SALES, now().plusHours(2), NO_MILL12);
        List<UploadRuleRow> rows = List.of(row("HRC", "WH01", "11", "3"), row("CRC", "WH01", "11", "3"),
                row("HRC", "WH02", "12", "600"), row("HRC", "WH02", "12", "20"), row(null, "WH03", "11", "5"));

        Filtered<UploadRuleRow> byV1 = queries.filter(E1, SALES, false, v2.effectiveAt().minusSeconds(1), rows,
                each -> each);
        assertThat(byV1.versionNo()).isEqualTo(1);
        assertThat(byV1.kept()).containsExactly(rows.get(0), rows.get(3), rows.get(4));
        assertThat(byV1.filtered()).isEqualTo(2);
        assertThat(byV1.undetermined()).as("大类没对上的那一行判断不了，留下并数出来").isEqualTo(1);

        // 规则变更只影响生效后上传的数据：同样的数据，晚一点收到就按新版本
        Filtered<UploadRuleRow> byV2 = queries.filter(E1, SALES, false, v2.effectiveAt(), rows, each -> each);
        assertThat(byV2.versionNo()).isEqualTo(2);
        assertThat(byV2.kept()).containsExactly(rows.get(0), rows.get(1), rows.get(4));
        assertThat(byV2.filtered()).isEqualTo(2);
        assertThat(byV2.undetermined()).isZero();

        // 日汇总记录：单笔吨位平台这一头不执行
        Filtered<UploadRuleRow> summary = queries.filter(E1, SALES, true, v1.effectiveAt(), rows, each -> each);
        assertThat(summary.kept()).containsExactly(rows.get(0), rows.get(2), rows.get(3), rows.get(4));
        assertThat(summary.filtered()).isEqualTo(1);

        // 别的数据类型、别家企业不受这份规则影响
        assertThat(queries.filter(E1, INVENTORY, false, now(), rows, each -> each).filtered()).isZero();
        assertThat(queries.filter(E2, SALES, false, now(), rows, each -> each).kept()).hasSize(5);
        assertThat(queries.filter(E1, SALES, false, now(), List.<UploadRuleRow>of(), each -> each).kept()).isEmpty();
        assertThatThrownBy(() -> queries.filter(E1, SALES, false, null, rows, each -> each))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 过滤_规则是全量上传的版本_什么都不过滤_带出版本号() {
        call(admin(E1), () -> {
            service.putDraft(SALES, List.of());
            service.trial(SALES);
            return service.save(SALES, Timing.NOW, null, null);
        });
        List<UploadRuleRow> rows = List.of(row("HRC", "WH01", "11", "3"), row(null, null, null, "1"));

        Filtered<UploadRuleRow> filtered = queries.filter(E1, SALES, false, now(), rows, each -> each);

        assertThat(filtered.kept()).isEqualTo(rows);
        assertThat(filtered.filtered()).isZero();
        assertThat(filtered.undetermined()).isZero();
        assertThat(filtered.versionNo()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ 并发、出错

    @Test
    void 保存的这一会儿草稿被别人换了内容_报3963_不生成版本() {
        saveNow(E1, SALES, ONLY_HRC);
        UploadRuleVersion draft = draft(E1, SALES, NO_BIG);
        trial(E1, SALES);
        audit.clear();
        beforeTx.set(() -> db.admin().update("UPDATE " + db.table() + " SET content_digest = ?, conditions = '[]' "
                + "WHERE version_id = ?", UploadRuleConditions.digest(List.of()), draft.versionId()));

        as(admin(E1), () -> assertError(() -> service.save(SALES, Timing.NOW, null, null),
                UploadRuleErrorCode.UPLOAD_RULE_CONFLICT));

        assertThat(stored(draft.versionId()).status()).isEqualTo(UploadRuleStatus.DRAFT);
        assertThat(queries.effectiveAt(E1, SALES, null).orElseThrow().versionNo()).isEqualTo(1);
        assertThat(heard).containsExactly(E1 + "/SALES/true");
        assertThat(audit.of(AuditAction.UPLOAD_RULE_CHANGE)).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.FAILURE);
    }

    @Test
    @Timeout(180)
    void 两个人同时给没有草稿的规则建草稿_只有一份草稿_另一个报3963() throws Exception {
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                String tons = Integer.toString(100 + i);
                Callable<Object> task = () -> {
                    start.await(10, TimeUnit.SECONDS);
                    try {
                        return call(admin(E1), () -> service.putDraft(SALES, List.of(new UploadRuleCondition(
                                UploadRuleMode.EXCLUDE, UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, List.of(tons)))));
                    } catch (BizException e) {
                        return e.errorCode();
                    }
                };
                futures.add(pool.submit(task));
            }
            start.countDown();
            int created = 0;
            for (Future<Object> future : futures) {
                Object result = future.get(60, TimeUnit.SECONDS);
                if (result instanceof UploadRuleVersion) {
                    created++;
                } else {
                    assertThat(result).isEqualTo(UploadRuleErrorCode.UPLOAD_RULE_CONFLICT);
                }
            }
            assertThat(created).isGreaterThanOrEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(rows()).as("一种数据类型同时最多一份草稿").isEqualTo(1);
    }

    @Test
    @Timeout(180)
    void 两个人同时保存同一份草稿_只生成一个版本() throws Exception {
        saveNow(E1, SALES, ONLY_HRC);
        draft(E1, SALES, NO_BIG);
        trial(E1, SALES);
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<Object> task = () -> {
                    start.await(10, TimeUnit.SECONDS);
                    try {
                        return call(admin(E1), () -> service.save(SALES, Timing.NOW, null, null));
                    } catch (BizException e) {
                        return e.errorCode();
                    }
                };
                futures.add(pool.submit(task));
            }
            start.countDown();
            int saved = 0;
            for (Future<Object> future : futures) {
                Object result = future.get(60, TimeUnit.SECONDS);
                if (result instanceof UploadRuleVersion) {
                    saved++;
                } else {
                    assertThat(result).isIn(UploadRuleErrorCode.UPLOAD_RULE_CONFLICT,
                            UploadRuleErrorCode.UPLOAD_RULE_DRAFT_NOT_FOUND);
                }
            }
            assertThat(saved).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(rows()).isEqualTo(2);
        assertThat(db.admin().queryForObject("SELECT COUNT(version_id) FROM " + db.table()
                + " WHERE status = 'ACTIVE'", Long.class)).isEqualTo(1);
        assertThat(queries.effectiveAt(E1, SALES, null).orElseThrow().versionNo()).isEqualTo(2);
    }

    @Test
    void 听的一方出错_保存一起回滚() {
        draft(E1, SALES, ONLY_HRC);
        trial(E1, SALES);
        listenerFails.set(true);

        assertThat(catchThrowable(() -> save(E1, SALES, Timing.NOW, null))).isInstanceOf(IllegalStateException.class);

        assertThat(overview(E1, SALES).draft().status()).isEqualTo(UploadRuleStatus.DRAFT);
        assertThat(queries.effectiveAt(E1, SALES, null)).isEmpty();
        listenerFails.set(false);
        assertThat(save(E1, SALES, Timing.NOW, null).versionNo()).isEqualTo(1);
    }

    @Test
    void 留痕写不进去_什么都不改() {
        UploadRuleVersion v1 = saveNow(E1, SALES, ONLY_HRC);
        saveNow(E1, SALES, NO_BIG);
        UploadRuleVersion pending = saveAt(E1, INVENTORY, now().plusHours(1), ONLY_WH01);
        UploadRuleVersion draft = draft(E2, SALES, ONLY_HRC);
        trial(E2, SALES);
        UploadRuleVersion trialed = stored(draft.versionId());
        long before = rows();
        audit.failWrites(true);

        as(admin(E1), () -> {
            assertThat(catchThrowable(() -> service.cancel(pending.versionId()))).isInstanceOf(BizException.class);
            assertThat(catchThrowable(() -> service.rollback(v1.versionId()))).isInstanceOf(BizException.class);
        });
        as(admin(E2), () -> {
            assertThat(catchThrowable(() -> service.putDraft(SALES, List.of(NO_BIG)))).isInstanceOf(BizException.class);
            assertThat(catchThrowable(() -> service.save(SALES, Timing.NOW, null, null)))
                    .isInstanceOf(BizException.class);
        });
        at(pending.effectiveAt().plusMinutes(1));
        assertThat(activator.activateDue(10)).as("留不了痕就不标成生效中，下一轮再试").isZero();
        audit.failWrites(false);

        assertThat(rows()).isEqualTo(before);
        assertThat(stored(pending.versionId())).isEqualTo(pending);
        assertThat(stored(draft.versionId())).isEqualTo(trialed);
        assertThat(heard).doesNotContain(E2 + "/SALES/true");
        // 标状态可以晚，执行不等它
        assertThat(queries.effectiveAt(E1, INVENTORY, null)).contains(pending);
        assertThat(activator.activateDue(10)).isEqualTo(1);
    }
}
