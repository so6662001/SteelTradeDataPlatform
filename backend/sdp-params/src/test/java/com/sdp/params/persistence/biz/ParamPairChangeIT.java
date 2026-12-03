package com.sdp.params.persistence.biz;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.AUDITOR_2;
import static com.sdp.params.ParamTestKit.SUPER;
import static com.sdp.params.ParamTestKit.SUPER_2;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.auth.Role;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.params.CachedParamReader;
import com.sdp.params.EffectiveMode;
import com.sdp.params.EffectiveStores;
import com.sdp.params.PairSubmitCommand;
import com.sdp.params.ParamCancelStatus;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamChangeStore;
import com.sdp.params.ParamEffectiveStore;
import com.sdp.params.ParamTestKit;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * “一起改”（k 和 k_价、最小回补批量里的一项或两项在一张变更单里）连真的 TiDB：用业务后台自己的账号、
 * 每个线程一条连接，表是照迁移脚本建的临时表（it_par_pair_ 开头）。
 * 看的是内存里看不出来的事：两个人同时提交只能成一个；各行要么一起写进去、一起改状态、一起生效，要么都不动；
 * 整张单一个申请编号、只有主的一行占着编号的唯一索引；生效和撤销撞在一起时不留半截；
 * 事务回滚以后不留只生效一条的样子。
 */
@SdpIntegrationTest
class ParamPairChangeIT {

    private static final String K = PlatformParams.DISCLOSURE_K.code();
    private static final String PRICE = PlatformParams.PRICE_K.code();
    private static final String BATCH = PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH.code();
    private static final int THREADS = 8;
    /** 变更标识各个测试各用一段，从这里往上取（和 ParamConcurrencyIT 的那一段不挨着）。 */
    private static final AtomicLong ID_BLOCK = new AtomicLong(9_512_000_000_000L);

    private static ParamsItDb.Tables tables;
    private static JdbcTemplate admin;
    private static JdbcTemplate bizJdbc;
    private static ExecutorService pool;

    private ParamTestKit kit;

    @BeforeAll
    static void createTables() {
        tables = ParamsItDb.createPar("pair");
        admin = ParamsItDb.admin();
        bizJdbc = ParamsItDb.as(SdpApp.BIZ_API);
        pool = Executors.newFixedThreadPool(THREADS);
    }

    @AfterAll
    static void dropTables() {
        pool.shutdownNow();
        tables.drop();
    }

    @BeforeEach
    void clean() {
        tables.truncate();
        kit = newKit(tables.changeStore(bizJdbc), tables.effectiveStores(bizJdbc));
    }

    /** 一个“应用实例”：自己的服务和生效任务，连同一套表。 */
    private static ParamTestKit newKit(ParamChangeStore changes, EffectiveStores effective) {
        return new ParamTestKit(changes, effective, ParamsItDb.transaction(bizJdbc), ID_BLOCK.addAndGet(1_000_000L));
    }

    private static PairSubmitCommand pairNow(String k, String batch) {
        return new PairSubmitCommand(k, null, batch, "测试用的变更原因", EffectiveMode.ON_APPROVAL, null, null,
                ParamTestKit.ANNOUNCE_OFF_REASON, true);
    }

    private static PairSubmitCommand pairAt(String k, String batch, LocalDateTime effectiveAt) {
        return new PairSubmitCommand(k, null, batch, "测试用的变更原因", EffectiveMode.AT_TIME, effectiveAt, null,
                ParamTestKit.ANNOUNCE_OFF_REASON, true);
    }

    private static PairSubmitCommand tripleNow(String k, String price, String batch) {
        return new PairSubmitCommand(k, price, batch, "测试用的变更原因", EffectiveMode.ON_APPROVAL, null, null,
                ParamTestKit.ANNOUNCE_OFF_REASON, true);
    }

    private static PairSubmitCommand tripleAt(String k, String price, String batch, LocalDateTime effectiveAt) {
        return new PairSubmitCommand(k, price, batch, "测试用的变更原因", EffectiveMode.AT_TIME, effectiveAt, null,
                ParamTestKit.ANNOUNCE_OFF_REASON, true);
    }

    /** 结果：成了，或者被拒绝时的错误码。 */
    private record Outcome(boolean ok, ErrorCode code) {
    }

    /** 几件事同时开始做，等全部做完。别的异常（不是业务拒绝）直接让测试失败。 */
    private static List<Outcome> together(List<Callable<?>> works) throws Exception {
        CyclicBarrier start = new CyclicBarrier(works.size());
        List<Future<Outcome>> futures = new ArrayList<>();
        for (Callable<?> work : works) {
            futures.add(pool.submit(() -> {
                start.await(20, TimeUnit.SECONDS);
                try {
                    work.call();
                    return new Outcome(true, null);
                } catch (BizException e) {
                    return new Outcome(false, e.errorCode());
                }
            }));
        }
        List<Outcome> outcomes = new ArrayList<>();
        for (Future<Outcome> future : futures) {
            outcomes.add(future.get(60, TimeUnit.SECONDS));
        }
        return outcomes;
    }

    private static CurrentUser reviewer(int i) {
        return ParamTestKit.user(9_512_100L + i, "op_super_" + i, Role.OP_SUPER);
    }

    private ParamChange change(long id) {
        return kit.changes.find(id).orElseThrow();
    }

    private Optional<EffectiveContent> effective(String code) {
        return kit.effective.platform().find(PlatformParams.CHANGE_TYPE, code);
    }

    private int rows(String where) {
        return admin.queryForObject("SELECT COUNT(*) FROM " + tables.change() + " WHERE " + where, Integer.class);
    }

    /** 提交并复核通过一张指定时间生效的变更单，把时钟拨到生效时间。返回主的一条的标识。 */
    private long approvedPairDue(ParamTestKit on, String k, String batch) {
        on.clock.set(ParamTestKit.START);
        long id = on.as(AUDITOR, () -> on.service.submitPair(pairAt(k, batch, on.now().plusDays(1)))).change()
                .changeId();
        on.as(SUPER, () -> on.service.approve(id, null));
        on.clock.set(ParamTestKit.START.plusDays(1));
        return id;
    }

    // ---------------------------------------------------------------- 走一遍

    @Test
    void 默认值上提交_另一个人复核_两条一起生效_库里的行和读参数的一方读到的都对() {
        ChangeView view = kit.as(AUDITOR, () -> kit.service.submitPair(pairNow("8", "9")));
        long leadId = view.change().changeId();
        long companionId = view.pair().partner().changeId();

        // 库里两行：变更单标识都是主的一条的标识，各占各的在途键，待发的通知只在主的一条上（已经当场发掉）
        List<Map<String, Object>> rows = admin.queryForList("SELECT change_id, object_key, pair_id, in_flight_key, "
                + "status, change_no, notice_pending FROM " + tables.change() + " ORDER BY change_id");
        assertThat(rows).hasSize(2);
        assertThat(rows).extracting(row -> ((Number) row.get("pair_id")).longValue())
                .containsExactly(leadId, leadId);
        assertThat(rows).extracting(row -> row.get("in_flight_key")).containsExactlyInAnyOrder(
                "PLATFORM_PARAM:" + K, "PLATFORM_PARAM:" + BATCH);
        assertThat(rows).extracting(row -> row.get("status")).containsOnly("IN_REVIEW");
        // 整张单一个申请编号（OQ-282）：两行的编号一样，只有主的一行占着编号的唯一索引
        assertThat(rows).extracting(row -> row.get("change_no")).containsOnly("CHG-20261123-01");
        assertThat(rows("change_id = " + leadId + " AND change_no_holder = 1")).isEqualTo(1);
        assertThat(rows("change_id = " + companionId + " AND change_no_holder IS NULL")).isEqualTo(1);
        assertThat(rows).extracting(row -> row.get("notice_pending")).containsOnlyNulls();
        assertThat(kit.notices).hasSize(1);

        // 提交人自己复核不了；另一个人复核通过，复核通过后即生效
        kit.rejected(AUDITOR, () -> kit.service.approve(leadId, "自己"), ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        assertThat(rows("status = 'IN_REVIEW'")).isEqualTo(2);
        ChangeView approved = kit.as(AUDITOR_2, () -> kit.service.approve(companionId, "同意"));
        assertThat(approved.change().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);

        assertThat(rows("status = 'EFFECTIVE' AND in_flight_key IS NULL AND version_no = 1 AND pair_id = "
                + leadId)).isEqualTo(2);
        assertThat(effective(K).orElseThrow())
                .isEqualTo(new EffectiveContent(PlatformParams.CHANGE_TYPE, K, 1, "8", kit.now(), leadId));
        assertThat(effective(BATCH).orElseThrow())
                .isEqualTo(new EffectiveContent(PlatformParams.CHANGE_TYPE, BATCH, 1, "9", kit.now(), companionId));

        // 读参数的一方：两项都是新值
        CachedParamReader reader = new CachedParamReader(kit.effective.platform(), kit.paramClock,
                Duration.ofSeconds(5));
        ParamSnapshot snapshot = reader.fresh();
        assertThat(snapshot.intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(8);
        assertThat(snapshot.intValue(PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH)).isEqualTo(9);
        assertThat(snapshot.unreadableCodes()).isEmpty();
        // 版本历史两边都看得出来自同一张变更单
        assertThat(kit.as(SUPER, () -> kit.service.versions(PlatformParams.CHANGE_TYPE, BATCH)).get(0).pair()
                .pairNo()).isEqualTo("CHG-20261123-01");
    }

    // ---------------------------------------------------------------- 并发提交

    @Test
    void 一起改和k的单项变更同时提交_只能成一个_不会留半张变更单() throws Exception {
        int pairWins = 0;
        for (int round = 0; round < 12; round++) {
            tables.truncate();
            // 最小回补批量先放到 10，k 的单项变更（调到 6）才是合规的
            kit.withBackfillBatchHeadroom();
            kit.events.clear();
            long delay = round % 3 * 4L;
            boolean pairFirst = round % 2 == 0;
            List<Outcome> outcomes = together(List.of(
                    () -> {
                        Thread.sleep(pairFirst ? 0 : delay);
                        return kit.as(AUDITOR, () -> kit.service.submitPair(pairNow("7", "12")));
                    },
                    () -> {
                        Thread.sleep(pairFirst ? delay : 0);
                        return kit.as(SUPER, () -> kit.service.submit(kit.platformNow(K, "6")));
                    }));

            assertThat(outcomes.stream().filter(Outcome::ok)).as("第 " + round + " 轮成的个数").hasSize(1);
            assertThat(outcomes.stream().filter(outcome -> !outcome.ok()).map(Outcome::code))
                    .containsExactly(ParamErrorCode.CHANGE_IN_FLIGHT);
            if (outcomes.get(0).ok()) {
                pairWins++;
                assertThat(rows("1 = 1")).isEqualTo(2);
                assertThat(rows("pair_id IS NOT NULL AND status = 'IN_REVIEW'")).isEqualTo(2);
            } else {
                assertThat(rows("1 = 1")).isEqualTo(1);
                assertThat(rows("pair_id IS NULL AND object_key = '" + K + "'")).isEqualTo(1);
            }
            assertThat(rows("in_flight_key = 'PLATFORM_PARAM:" + K + "'")).isEqualTo(1);
        }
        System.out.println("一起改与 k 单项变更同时提交 12 轮：一起改赢 " + pairWins + " 轮");
    }

    @Test
    void 一起改和最小回补批量的单项变更同时提交_只能成一个_主的一条也不会留下() throws Exception {
        int pairWins = 0;
        for (int round = 0; round < 12; round++) {
            tables.truncate();
            long delay = round % 3 * 4L;
            boolean pairFirst = round % 2 == 0;
            List<Outcome> outcomes = together(List.of(
                    () -> {
                        Thread.sleep(pairFirst ? 0 : delay);
                        return kit.as(AUDITOR, () -> kit.service.submitPair(pairNow("7", "7")));
                    },
                    () -> {
                        Thread.sleep(pairFirst ? delay : 0);
                        return kit.as(SUPER, () -> kit.service.submit(kit.platformNow(BATCH, "6")));
                    }));

            assertThat(outcomes.stream().filter(Outcome::ok)).as("第 " + round + " 轮成的个数").hasSize(1);
            assertThat(outcomes.stream().filter(outcome -> !outcome.ok()).map(Outcome::code))
                    .containsExactly(ParamErrorCode.CHANGE_IN_FLIGHT);
            if (outcomes.get(0).ok()) {
                pairWins++;
                assertThat(rows("pair_id IS NOT NULL AND status = 'IN_REVIEW'")).isEqualTo(2);
                assertThat(rows("1 = 1")).isEqualTo(2);
            } else {
                // 随行的那一条撞上了，主的一条（k）也没有留下
                assertThat(rows("1 = 1")).isEqualTo(1);
                assertThat(rows("object_key = '" + K + "'")).isZero();
                assertThat(rows("pair_id IS NOT NULL")).isZero();
            }
        }
        System.out.println("一起改与最小回补批量单项变更同时提交 12 轮：一起改赢 " + pairWins + " 轮");
    }

    @Test
    void 八个人同时提交一起改_只成一张_库里正好两行() throws Exception {
        for (int round = 0; round < 4; round++) {
            tables.truncate();
            kit.events.clear();
            List<Callable<?>> works = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                CurrentUser user = reviewer(i);
                String value = Integer.toString(6 + i % 3);
                works.add(() -> kit.as(user, () -> kit.service.submitPair(pairNow(value, value))));
            }
            List<Outcome> outcomes = together(works);

            assertThat(outcomes.stream().filter(Outcome::ok)).hasSize(1);
            assertThat(outcomes.stream().filter(outcome -> !outcome.ok()).map(Outcome::code))
                    .containsOnly(ParamErrorCode.CHANGE_IN_FLIGHT);
            assertThat(rows("1 = 1")).isEqualTo(2);
            List<ParamChange> inFlight = kit.changes.findInFlightOfType(PlatformParams.CHANGE_TYPE);
            assertThat(inFlight).hasSize(2);
            // 两行是同一个人提交的同一张变更单，两个新值是他填的那一对
            assertThat(inFlight.get(0).pairId()).isEqualTo(inFlight.get(1).pairId());
            assertThat(inFlight.get(0).submitter()).isEqualTo(inFlight.get(1).submitter());
            assertThat(inFlight.get(0).afterValue()).isEqualTo(inFlight.get(1).afterValue());
            assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.SUBMITTED,
                    ParamChangeEventType.SUBMITTED);
        }
    }

    @Test
    void 一起改_k的单项_最小回补批量的单项三方同时提交_要么一起改成要么它不留一行() throws Exception {
        for (int round = 0; round < 10; round++) {
            tables.truncate();
            kit.withBackfillBatchHeadroom();
            List<Outcome> outcomes = together(List.of(
                    () -> kit.as(AUDITOR, () -> kit.service.submitPair(pairNow("7", "12"))),
                    () -> kit.as(SUPER, () -> kit.service.submit(kit.platformNow(K, "6"))),
                    () -> kit.as(AUDITOR_2, () -> kit.service.submit(kit.platformNow(BATCH, "11")))));

            // 互相冲突的只会按“已有在途变更”拒绝（两条单项之间还可能按约束互相拒绝，这里的取值不会）
            assertThat(outcomes.stream().filter(outcome -> !outcome.ok()).map(Outcome::code))
                    .containsOnly(ParamErrorCode.CHANGE_IN_FLIGHT);
            if (outcomes.get(0).ok()) {
                assertThat(outcomes.get(1).ok()).isFalse();
                assertThat(outcomes.get(2).ok()).isFalse();
                assertThat(rows("pair_id IS NOT NULL")).isEqualTo(2);
                assertThat(rows("1 = 1")).isEqualTo(2);
            } else {
                assertThat(outcomes.get(1).ok() || outcomes.get(2).ok()).isTrue();
                assertThat(rows("pair_id IS NOT NULL")).isZero();
            }
            // 任何时候一个对象最多一条在途的
            assertThat(rows("in_flight_key = 'PLATFORM_PARAM:" + K + "'")).isLessThanOrEqualTo(1);
            assertThat(rows("in_flight_key = 'PLATFORM_PARAM:" + BATCH + "'")).isLessThanOrEqualTo(1);
        }
    }

    // ---------------------------------------------------------------- 并发复核

    @Test
    void 八个人同时复核同一张变更单_有通过有驳回_对哪一条下手的都有_只有一个成_两行的结果一样() throws Exception {
        for (int round = 0; round < 6; round++) {
            tables.truncate();
            kit.events.clear();
            ChangeView view = kit.as(AUDITOR,
                    () -> kit.service.submitPair(pairAt("8", "8", kit.now().plusDays(2))));
            long leadId = view.change().changeId();
            long companionId = view.pair().partner().changeId();

            List<Callable<?>> works = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                CurrentUser user = reviewer(i);
                boolean approve = i % 2 == 0;
                long target = i % 4 < 2 ? leadId : companionId;
                works.add(() -> kit.as(user, () -> approve ? kit.service.approve(target, "同意 " + user.account())
                        : kit.service.reject(target, "驳回 " + user.account())));
            }
            List<Outcome> outcomes = together(works);

            assertThat(outcomes.stream().filter(Outcome::ok)).as("第 " + round + " 轮成的个数").hasSize(1);
            assertThat(outcomes.stream().filter(outcome -> !outcome.ok()).map(Outcome::code))
                    .hasSize(THREADS - 1).containsOnly(CommonErrorCode.STATE_CONFLICT);
            int winner = 0;
            while (!outcomes.get(winner).ok()) {
                winner++;
            }
            ParamChangeStatus expected = winner % 2 == 0 ? ParamChangeStatus.PENDING_EFFECTIVE
                    : ParamChangeStatus.REJECTED;
            for (long id : List.of(leadId, companionId)) {
                ParamChange after = change(id);
                assertThat(after.status()).isEqualTo(expected);
                assertThat(after.reviewer().id()).isEqualTo(reviewer(winner).userId());
                assertThat(after.reviewComment()).endsWith(reviewer(winner).account());
            }
            assertThat(kit.eventTypes().stream().filter(type -> type == ParamChangeEventType.APPROVED
                    || type == ParamChangeEventType.REJECTED)).hasSize(2);
        }
    }

    @Test
    void 提交人和别人同时复核_提交人每一次都被拒绝_两行的复核人都不是他() throws Exception {
        for (int round = 0; round < 6; round++) {
            tables.truncate();
            ChangeView view = kit.as(SUPER, () -> kit.service.submitPair(pairAt("8", "8", kit.now().plusDays(2))));
            long leadId = view.change().changeId();
            long companionId = view.pair().partner().changeId();
            List<Callable<?>> works = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                boolean approve = i % 2 == 0;
                long target = i < 2 ? leadId : companionId;
                works.add(() -> kit.as(SUPER, () -> approve ? kit.service.approve(target, null)
                        : kit.service.reject(target, "x")));
            }
            for (int i = 0; i < 4; i++) {
                CurrentUser user = reviewer(i);
                long target = i < 2 ? leadId : companionId;
                works.add(() -> kit.as(user, () -> kit.service.approve(target, null)));
            }
            List<Outcome> outcomes = together(works);

            for (int i = 0; i < 4; i++) {
                assertThat(outcomes.get(i).ok()).as("提交人自己的第 " + i + " 次").isFalse();
                assertThat(outcomes.get(i).code()).isIn(ParamErrorCode.SELF_REVIEW_FORBIDDEN,
                        CommonErrorCode.STATE_CONFLICT);
            }
            assertThat(outcomes.subList(4, 8).stream().filter(Outcome::ok)).hasSize(1);
            for (long id : List.of(leadId, companionId)) {
                assertThat(change(id).status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
                assertThat(change(id).reviewer().id()).isNotEqualTo(SUPER.userId());
            }
        }
    }

    // ---------------------------------------------------------------- 生效

    @Test
    void 两个实例同时跑生效任务_一张变更单只生效一次_两条各一个版本() throws Exception {
        ParamTestKit other = newKit(tables.changeStore(bizJdbc), tables.effectiveStores(bizJdbc));
        for (int round = 0; round < 4; round++) {
            tables.truncate();
            kit.events.clear();
            other.events.clear();
            long leadId = approvedPairDue(kit, "8", "8");
            other.clock.set(kit.now());
            long companionId = kit.changes.findPair(leadId).get(1).changeId();

            List<Integer> activated = new ArrayList<>();
            List<Callable<?>> works = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                ParamTestKit instance = i % 2 == 0 ? kit : other;
                works.add(() -> {
                    int count = instance.activator.activateDue();
                    synchronized (activated) {
                        activated.add(count);
                    }
                    return count;
                });
            }
            assertThat(together(works)).allSatisfy(outcome -> assertThat(outcome.ok()).isTrue());

            assertThat(activated.stream().mapToInt(Integer::intValue).sum()).isEqualTo(2);
            for (long id : List.of(leadId, companionId)) {
                assertThat(change(id).status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
                assertThat(change(id).versionNo()).isEqualTo(1);
            }
            assertThat(effective(K).orElseThrow().changeId()).isEqualTo(leadId);
            assertThat(effective(K).orElseThrow().versionNo()).isEqualTo(1);
            assertThat(effective(BATCH).orElseThrow().changeId()).isEqualTo(companionId);
            assertThat(effective(BATCH).orElseThrow().versionNo()).isEqualTo(1);
            long events = kit.eventTypes().stream().filter(type -> type == ParamChangeEventType.ACTIVATED).count()
                    + other.eventTypes().stream().filter(type -> type == ParamChangeEventType.ACTIVATED).count();
            assertThat(events).isEqualTo(2);
            assertThat(kit.activator.activateDue() + other.activator.activateDue()).isZero();
        }
    }

    @Test
    @Timeout(240)
    void 生效和复核通过撤销同时发生_只有一个成_三行要么都生效要么都撤销() throws Exception {
        ParamTestKit other = newKit(tables.changeStore(bizJdbc), tables.effectiveStores(bizJdbc));
        int activatedRounds = 0;
        for (int round = 0; round < 12; round++) {
            tables.truncate();
            kit.clock.set(ParamTestKit.START);
            long leadId = kit.as(AUDITOR, () -> kit.service.submitPair(tripleAt("8", "12", "8",
                    kit.now().plusDays(1)))).change().changeId();
            kit.as(SUPER, () -> kit.service.approve(leadId, null));
            List<Long> ids = kit.changes.findPair(leadId).stream().map(ParamChange::changeId).toList();
            assertThat(ids).hasSize(3);
            long target = ids.get(round % 3);
            // 撤销要另一人复核：先申请（整张单进撤销待复核），到了生效时间另一人复核通过和生效任务撞在一起
            kit.as(SUPER, () -> kit.service.cancel(target, "同时撤销"));
            assertThat(rows("status = 'CANCEL_REVIEW'")).isEqualTo(3);
            kit.clock.set(ParamTestKit.START.plusDays(1));
            other.clock.set(kit.now());

            boolean[] activated = new boolean[1];
            long cancelDelay = round * 6L;
            List<Outcome> outcomes = together(List.of(
                    () -> activated[0] = other.activator.activate(target),
                    () -> {
                        Thread.sleep(cancelDelay);
                        return kit.as(SUPER_2, () -> kit.service.approveCancel(target, null));
                    }));

            assertThat(outcomes.get(0).ok()).isTrue();
            if (activated[0]) {
                activatedRounds++;
                assertThat(outcomes.get(1).code()).isEqualTo(CommonErrorCode.STATE_CONFLICT);
                for (long id : ids) {
                    assertThat(change(id).status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
                    assertThat(change(id).withdrawnAt()).isNull();
                    assertThat(change(id).versionNo()).isEqualTo(1);
                    assertThat(change(id).cancelRequest().status()).isEqualTo(ParamCancelStatus.CLOSED);
                }
                assertThat(effective(K).orElseThrow().changeId()).isEqualTo(leadId);
                assertThat(effective(PRICE).orElseThrow().changeId()).isEqualTo(ids.get(1));
                assertThat(effective(BATCH).orElseThrow().changeId()).isEqualTo(ids.get(2));
            } else {
                assertThat(outcomes.get(1).ok()).isTrue();
                for (long id : ids) {
                    assertThat(change(id).status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
                    assertThat(change(id).activatedAt()).isNull();
                    assertThat(change(id).versionNo()).isNull();
                    assertThat(change(id).cancelRequest().status()).isEqualTo(ParamCancelStatus.APPROVED);
                }
                assertThat(effective(K)).isEmpty();
                assertThat(effective(PRICE)).isEmpty();
                assertThat(effective(BATCH)).isEmpty();
            }
            assertThat(rows("in_flight_key IS NOT NULL")).isZero();
        }
        System.out.println("变更单的生效与复核通过撤销竞争 12 轮：生效赢 " + activatedRounds + " 轮，撤销赢 "
                + (12 - activatedRounds) + " 轮");
    }

    @Test
    @Timeout(240)
    void 生效和申请撤销同时发生_整张单照常生效_三行的撤销申请要么都没有要么都关闭() throws Exception {
        ParamTestKit other = newKit(tables.changeStore(bizJdbc), tables.effectiveStores(bizJdbc));
        int closedRounds = 0;
        for (int round = 0; round < 10; round++) {
            tables.truncate();
            kit.clock.set(ParamTestKit.START);
            long leadId = kit.as(AUDITOR, () -> kit.service.submitPair(tripleAt("8", "12", "8",
                    kit.now().plusDays(1)))).change().changeId();
            kit.as(SUPER, () -> kit.service.approve(leadId, null));
            List<Long> ids = kit.changes.findPair(leadId).stream().map(ParamChange::changeId).toList();
            kit.clock.set(ParamTestKit.START.plusDays(1));
            other.clock.set(kit.now());

            boolean[] activated = new boolean[1];
            long activateDelay = round * 4L;
            long target = ids.get(round % 3);
            List<Outcome> outcomes = together(List.of(
                    () -> {
                        Thread.sleep(activateDelay);
                        return activated[0] = other.activator.activate(target);
                    },
                    () -> kit.as(SUPER, () -> kit.service.cancel(target, "同时申请撤销"))));

            assertThat(outcomes.get(0).ok()).isTrue();
            if (!activated[0]) {
                // 生效任务这一次没动（动手时整张单已经成了撤销待复核），下一轮照常生效
                assertThat(outcomes.get(1).ok()).isTrue();
                assertThat(rows("status = 'CANCEL_REVIEW'")).isEqualTo(3);
                assertThat(other.activator.activateDue()).isEqualTo(3);
            }
            assertThat(rows("status = 'EFFECTIVE' AND version_no = 1")).isEqualTo(3);
            assertThat(effective(K).orElseThrow().changeId()).isEqualTo(leadId);
            if (outcomes.get(1).ok()) {
                closedRounds++;
                assertThat(rows("cancel_status = 'CLOSED'")).isEqualTo(3);
            } else {
                assertThat(outcomes.get(1).code()).isEqualTo(CommonErrorCode.STATE_CONFLICT);
                assertThat(rows("cancel_status IS NOT NULL")).isZero();
            }
        }
        System.out.println("变更单的生效与申请撤销竞争 10 轮：撤销申请提成了随后关闭 " + closedRounds + " 轮，没提成 "
                + (10 - closedRounds) + " 轮");
    }

    // ---------------------------------------------------------------- 事务：不留只动了一条的样子

    /** 写生效表时，指定的那个对象写完以后出错。 */
    private static ParamEffectiveStore failingAfterPut(ParamEffectiveStore real, String objectKey, boolean[] failing) {
        return new ParamEffectiveStore() {
            @Override
            public Optional<EffectiveContent> find(String paramType, String key) {
                return real.find(paramType, key);
            }

            @Override
            public List<EffectiveContent> findAll(String paramType) {
                return real.findAll(paramType);
            }

            @Override
            public void put(EffectiveContent content, LocalDateTime now) {
                real.put(content, now);
                if (failing[0] && content.objectKey().equals(objectKey)) {
                    throw new IllegalStateException("写完生效表以后出错");
                }
            }
        };
    }

    @Test
    void 生效到一半出错_不管错在哪一条_整个事务回滚_两条都还是待生效_下一轮再一起生效() {
        for (String failOn : List.of(BATCH, K)) {
            tables.truncate();
            EffectiveStores real = tables.effectiveStores(bizJdbc);
            boolean[] failing = {true};
            ParamTestKit broken = newKit(tables.changeStore(bizJdbc),
                    new EffectiveStores(failingAfterPut(real.platform(), failOn, failing), real.rules()));
            long leadId = approvedPairDue(broken, "8", "9");
            long companionId = broken.changes.findPair(leadId).get(1).changeId();

            assertThatThrownBy(() -> broken.activator.activate(leadId)).as(failOn)
                    .isInstanceOf(IllegalStateException.class);
            // 两条的状态更新、生效表里的行都回滚了：不会出现只生效了一条
            for (long id : List.of(leadId, companionId)) {
                assertThat(change(id).status()).as(failOn).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
                assertThat(change(id).versionNo()).as(failOn).isNull();
                assertThat(change(id).activatedAt()).as(failOn).isNull();
            }
            assertThat(effective(K)).as(failOn).isEmpty();
            assertThat(effective(BATCH)).as(failOn).isEmpty();
            assertThat(broken.eventTypes()).doesNotContain(ParamChangeEventType.ACTIVATED);
            // 整轮的生效任务不因为这一张出错而中断
            assertThat(broken.activator.activateDue()).isZero();
            assertThat(rows("status = 'PENDING_EFFECTIVE'")).isEqualTo(2);

            failing[0] = false;
            assertThat(broken.activator.activateDue()).isEqualTo(2);
            assertThat(effective(K).orElseThrow().value()).isEqualTo("8");
            assertThat(effective(BATCH).orElseThrow().value()).isEqualTo("9");
            assertThat(rows("status = 'EFFECTIVE' AND version_no = 1")).isEqualTo(2);
        }
    }

    @Test
    void 生效时后做的那一条改不动_先做的那一条也回滚_两条都不生效() {
        long[] lead = new long[1];
        // 事务里最小回补批量那一条已经改成了已生效，轮到 k 之前，k 那一行被别的途径改成了已撤回（正常的流程里不会有）
        ParamChangeStore store = before(tables.changeStore(bizJdbc), "activate", args -> {
            if (((Long) args[0]) == lead[0]) {
                admin.update("UPDATE " + tables.change()
                        + " SET status = 'WITHDRAWN', in_flight_key = NULL WHERE change_id = ?", lead[0]);
            }
        });
        ParamTestKit odd = newKit(store, tables.effectiveStores(bizJdbc));
        long leadId = approvedPairDue(odd, "8", "9");
        long companionId = odd.changes.findPair(leadId).get(1).changeId();
        lead[0] = leadId;
        odd.events.clear();

        assertThat(odd.activator.activate(companionId)).isFalse();

        // 最小回补批量那一条的状态、版本号、生效表里的行一起回滚了
        assertThat(change(leadId).status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
        assertThat(change(companionId).status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(change(companionId).versionNo()).isNull();
        assertThat(change(companionId).activatedAt()).isNull();
        assertThat(effective(BATCH)).isEmpty();
        assertThat(effective(K)).isEmpty();
        assertThat(odd.events).isEmpty();
        // 之后每一轮都不生效：一张不完整的变更单不会生效出只有一条的结果
        assertThat(odd.activator.activateDue()).isZero();
        assertThat(effective(BATCH)).isEmpty();
    }

    @Test
    void 三项一起改_库里三行一个申请编号_一起复核通过一起生效_读参数的一方读到三个新值() {
        ChangeView view = kit.as(AUDITOR, () -> kit.service.submitPair(tripleNow("8", "12", "9")));
        long leadId = view.change().changeId();

        List<Map<String, Object>> rows = admin.queryForList("SELECT change_id, object_key, pair_id, change_no, "
                + "change_no_holder, in_flight_key, announce_days, announce_off_reason, announce_at FROM "
                + tables.change() + " ORDER BY change_id");
        assertThat(rows).hasSize(3);
        assertThat(rows).extracting(row -> row.get("object_key")).containsExactlyInAnyOrder(K, PRICE, BATCH);
        assertThat(rows).extracting(row -> ((Number) row.get("pair_id")).longValue()).containsOnly(leadId);
        assertThat(rows).extracting(row -> row.get("change_no")).containsOnly("CHG-20261123-01");
        assertThat(rows).filteredOn(row -> row.get("change_no_holder") != null)
                .extracting(row -> ((Number) row.get("change_id")).longValue()).containsExactly(leadId);
        assertThat(rows).extracting(row -> row.get("in_flight_key")).containsExactlyInAnyOrder(
                "PLATFORM_PARAM:" + K, "PLATFORM_PARAM:" + PRICE, "PLATFORM_PARAM:" + BATCH);
        // 关闭提前公告的原因三行都记着
        assertThat(rows).extracting(row -> row.get("announce_off_reason"))
                .containsOnly(ParamTestKit.ANNOUNCE_OFF_REASON);
        assertThat(rows).extracting(row -> row.get("announce_at")).containsOnlyNulls();

        // 对变更单里哪一条做都是整张单一起：这里用最后一条（最小回补批量）
        kit.as(SUPER, () -> kit.service.approve(view.pair().partners().get(1).changeId(), "同意"));
        assertThat(rows("status = 'EFFECTIVE' AND version_no = 1 AND in_flight_key IS NULL")).isEqualTo(3);
        assertThat(effective(K).orElseThrow().value()).isEqualTo("8");
        assertThat(effective(PRICE).orElseThrow().value()).isEqualTo("12");
        assertThat(effective(BATCH).orElseThrow().value()).isEqualTo("9");

        // 下一张单的编号接着往下排，不因为上一张有三行就跳号
        ChangeView next = kit.as(AUDITOR, () -> kit.service.submitPair(tripleNow("9", "13", "10")));
        assertThat(next.change().changeNo()).isEqualTo("CHG-20261123-02");
        assertThat(rows("change_no = 'CHG-20261123-02'")).isEqualTo(3);
        assertThat(rows("change_no = 'CHG-20261123-02' AND change_no_holder = 1")).isEqualTo(1);
    }

    @Test
    void 三项一起改_指定时间生效_申请撤销另一人复核通过_三行一起撤销_在途键都清掉() {
        ChangeView view = kit.as(AUDITOR,
                () -> kit.service.submitPair(tripleAt("8", "12", "9", kit.now().plusDays(1))));
        long leadId = view.change().changeId();
        kit.as(SUPER, () -> kit.service.approve(leadId, null));

        kit.as(AUDITOR, () -> kit.service.cancel(view.pair().partners().get(1).changeId(), "不调了"));
        assertThat(rows("status = 'CANCEL_REVIEW' AND cancel_status = 'APPLIED' AND in_flight_key IS NOT NULL"))
                .isEqualTo(3);
        // 申请的人自己复核不了
        kit.rejected(AUDITOR, () -> kit.service.approveCancel(leadId, null), ParamErrorCode.SELF_REVIEW_FORBIDDEN);
        assertThat(rows("status = 'CANCEL_REVIEW'")).isEqualTo(3);

        kit.as(SUPER, () -> kit.service.approveCancel(leadId, "同意撤销"));
        assertThat(rows("status = 'WITHDRAWN' AND cancel_status = 'APPROVED' AND in_flight_key IS NULL"))
                .isEqualTo(3);
        kit.clock.set(ParamTestKit.START.plusDays(1));
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(effective(K)).isEmpty();
        // 撤销以后三项都可以重新提交
        assertThat(kit.as(AUDITOR, () -> kit.service.submitPair(tripleNow("8", "12", "9"))).change().changeNo())
                .isEqualTo("CHG-20261124-01");
    }

    @Test
    @Timeout(240)
    void 变更单和单项变更同时提交_申请编号不重_每张变更单的各行编号相同() throws Exception {
        for (int round = 0; round < 4; round++) {
            tables.truncate();
            kit.clock.set(ParamTestKit.START);
            ParamTestKit other = newKit(tables.changeStore(bizJdbc), tables.effectiveStores(bizJdbc));
            ParamTestKit third = newKit(tables.changeStore(bizJdbc), tables.effectiveStores(bizJdbc));
            List<Outcome> outcomes = together(List.of(
                    () -> kit.as(AUDITOR, () -> kit.service.submitPair(tripleNow("8", "12", "9"))),
                    () -> other.as(AUDITOR_2, () -> other.service.submit(other.platformNow("disclosure.nMin", "25"))),
                    () -> third.as(SUPER, () -> third.service.submit(
                            third.platformNow("disclosure.dominance1", "45")))));

            assertThat(outcomes).allMatch(Outcome::ok);
            // 5 行、3 个编号：变更单的三行一个编号，两条单项变更各一个
            assertThat(rows("1 = 1")).isEqualTo(5);
            List<String> numbers = admin.queryForList("SELECT DISTINCT change_no FROM " + tables.change()
                    + " ORDER BY change_no", String.class);
            assertThat(numbers).containsExactly("CHG-20261123-01", "CHG-20261123-02", "CHG-20261123-03");
            assertThat(rows("change_no_holder = 1")).isEqualTo(3);
            assertThat(admin.queryForObject("SELECT COUNT(DISTINCT change_no) FROM " + tables.change()
                    + " WHERE pair_id IS NOT NULL", Integer.class)).isEqualTo(1);
        }
    }

    /** 包一层存取：调用指定的方法之前先做一件事（用来在两步之间插进一个不该出现的改动）。 */
    private static ParamChangeStore before(ParamChangeStore real, String method, Consumer<Object[]> first) {
        return (ParamChangeStore) Proxy.newProxyInstance(ParamChangeStore.class.getClassLoader(),
                new Class<?>[] {ParamChangeStore.class}, (proxy, called, args) -> {
                    if (called.getName().equals(method)) {
                        first.accept(args);
                    }
                    try {
                        return called.invoke(real, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    @Test
    void 改状态时只改到一行_整个回滚_不留一条动了一条没动() {
        for (String method : List.of("approvePair", "rejectPair", "withdrawPair")) {
            tables.truncate();
            long[] companion = new long[1];
            // 在服务层查完状态、真正去改之前，随行的那一条被别的途径改成了已驳回（正常的流程里不会有）
            ParamChangeStore store = before(tables.changeStore(bizJdbc), method, args -> admin.update(
                    "UPDATE " + tables.change() + " SET status = 'REJECTED', in_flight_key = NULL WHERE change_id = ?",
                    companion[0]));
            ParamTestKit odd = newKit(store, tables.effectiveStores(bizJdbc));
            ChangeView view = odd.as(AUDITOR, () -> odd.service.submitPair(pairNow("8", "8")));
            long leadId = view.change().changeId();
            companion[0] = view.pair().partner().changeId();
            odd.events.clear();

            switch (method) {
                case "approvePair" -> odd.rejected(SUPER, () -> odd.service.approve(leadId, "同意"),
                        CommonErrorCode.STATE_CONFLICT);
                case "rejectPair" -> odd.rejected(SUPER, () -> odd.service.reject(leadId, "不同意"),
                        CommonErrorCode.STATE_CONFLICT);
                default -> odd.rejected(AUDITOR, () -> odd.service.withdraw(leadId), CommonErrorCode.STATE_CONFLICT);
            }

            // 主的一条那一行的更新回滚了：还是待复核，没有复核人、撤回人，在途键还在
            ParamChange lead = change(leadId);
            assertThat(lead.status()).as(method).isEqualTo(ParamChangeStatus.IN_REVIEW);
            assertThat(lead.reviewer()).as(method).isNull();
            assertThat(lead.withdrawnBy()).as(method).isNull();
            assertThat(rows("change_id = " + leadId + " AND in_flight_key IS NOT NULL")).as(method).isEqualTo(1);
            assertThat(effective(K)).isEmpty();
            assertThat(effective(BATCH)).isEmpty();
            assertThat(odd.events).as(method).isEmpty();
        }
    }

    @Test
    void 申请撤销_复核撤销时只改到一部分行_整个回滚() {
        for (String method : List.of("requestCancelPair", "approveCancelPair", "rejectCancelPair")) {
            tables.truncate();
            long[] odd1 = new long[1];
            // 在服务层查完状态、真正去改之前，随行的一条被别的途径改成了已撤回（正常的流程里不会有）
            ParamChangeStore store = before(tables.changeStore(bizJdbc), method, args -> admin.update(
                    "UPDATE " + tables.change() + " SET status = 'WITHDRAWN', in_flight_key = NULL WHERE change_id = ?",
                    odd1[0]));
            ParamTestKit odd = newKit(store, tables.effectiveStores(bizJdbc));
            ChangeView view = odd.as(AUDITOR,
                    () -> odd.service.submitPair(tripleAt("8", "12", "8", odd.now().plusDays(1))));
            long leadId = view.change().changeId();
            // 返回的是主的一条，partners 是另外两条：k_价、最小回补批量
            long companionId = view.pair().partners().get(0).changeId();
            odd.as(SUPER, () -> odd.service.approve(leadId, null));
            ParamChangeStatus expected = ParamChangeStatus.PENDING_EFFECTIVE;
            if (!method.equals("requestCancelPair")) {
                odd.as(SUPER, () -> odd.service.cancel(leadId, "不调了"));
                expected = ParamChangeStatus.CANCEL_REVIEW;
            }
            odd1[0] = view.pair().partners().get(1).changeId();
            odd.events.clear();

            switch (method) {
                case "requestCancelPair" -> odd.rejected(SUPER, () -> odd.service.cancel(leadId, "不调了"),
                        CommonErrorCode.STATE_CONFLICT);
                case "approveCancelPair" -> odd.rejected(SUPER_2, () -> odd.service.approveCancel(leadId, null),
                        CommonErrorCode.STATE_CONFLICT);
                default -> odd.rejected(SUPER_2, () -> odd.service.rejectCancel(leadId, "不同意"),
                        CommonErrorCode.STATE_CONFLICT);
            }

            // 先改到的两行回滚了：状态、撤销申请上的复核人都没动
            for (long id : List.of(leadId, companionId)) {
                ParamChange row = change(id);
                assertThat(row.status()).as(method).isEqualTo(expected);
                assertThat(row.withdrawnBy()).as(method).isNull();
                if (method.equals("requestCancelPair")) {
                    assertThat(row.cancelRequest()).as(method).isNull();
                } else {
                    assertThat(row.cancelRequest().status()).as(method).isEqualTo(ParamCancelStatus.APPLIED);
                    assertThat(row.cancelRequest().reviewer()).as(method).isNull();
                }
            }
            assertThat(odd.events).as(method).isEmpty();
            // 这样一张不完整的变更单到时间也不生效
            odd.clock.set(ParamTestKit.START.plusDays(1));
            assertThat(odd.activator.activateDue()).as(method).isZero();
            assertThat(effective(K)).isEmpty();
            assertThat(effective(PRICE)).isEmpty();
            assertThat(effective(BATCH)).isEmpty();
        }
    }

    @Test
    void 生效那一刻约束已经不成立_两条都不生效_库里没有半截() {
        // k_价先放到 20，给 k 留出余地
        long priceK = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(PlatformParams.PRICE_K.code(), "20")))
                .change().changeId();
        kit.as(SUPER, () -> kit.service.approve(priceK, null));
        long leadId = approvedPairDue(kit, "12", "12");
        long companionId = kit.changes.findPair(leadId).get(1).changeId();
        // 模拟复核以后 N_min 生效的值成了 10（正常的流程里进不来，这里直接写生效表）
        kit.effective.platform().put(new EffectiveContent(PlatformParams.CHANGE_TYPE,
                PlatformParams.DISCLOSURE_N_MIN.code(), 1, "10", kit.now(), 0L), kit.now());

        assertThat(kit.activator.activateDue()).isZero();
        assertThatThrownBy(() -> kit.activator.activate(leadId)).isInstanceOf(BizException.class)
                .extracting(error -> ((BizException) error).errorCode())
                .isEqualTo(ParamErrorCode.CONSTRAINT_CONFLICT);
        for (long id : List.of(leadId, companionId)) {
            assertThat(change(id).status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
            assertThat(change(id).versionNo()).isNull();
        }
        assertThat(effective(K)).isEmpty();
        assertThat(effective(BATCH)).isEmpty();
        // 可以在生效前撤销：一人申请，另一人复核
        assertThat(kit.as(SUPER, () -> kit.service.cancel(leadId, "约束不成立了")).change().status())
                .isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
        // 撤销待复核的时候生效任务照样每轮都试，约束不成立就还是不生效
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(kit.as(SUPER_2, () -> kit.service.approveCancel(leadId, null)).change().status())
                .isEqualTo(ParamChangeStatus.WITHDRAWN);
        assertThat(rows("in_flight_key IS NOT NULL")).isZero();
    }
}
