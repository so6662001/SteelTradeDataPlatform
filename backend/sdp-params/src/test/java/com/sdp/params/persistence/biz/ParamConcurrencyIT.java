package com.sdp.params.persistence.biz;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.SUPER;
import static com.sdp.params.ParamTestKit.SUPER_2;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.Role;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ParamDefinition;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.ParamGroup;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.params.EffectiveStores;
import com.sdp.params.ParamCancelRequest;
import com.sdp.params.ParamCancelStatus;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamEffectiveStore;
import com.sdp.params.ParamTestKit;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 并发：连真的 TiDB、用业务后台自己的账号、每个线程一条连接。同一条变更同时被几个人复核只有一个成；
 * 同一个对象同时提交只有一条进得去；几个实例同时跑生效任务每条只生效一次；生效和复核通过撤销同时发生只有一个成；
 * 生效和申请撤销同时发生变更照常生效；同一条撤销申请同时被几个人复核只有一个成。
 */
@SdpIntegrationTest
class ParamConcurrencyIT {

    private static final int THREADS = 8;
    /** 变更标识各个测试各用一段，从这里往上取。 */
    private static final AtomicLong ID_BLOCK = new AtomicLong(9_510_000_000_000L);

    private static ParamsItDb.Tables tables;
    private static JdbcTemplate admin;
    private static JdbcTemplate bizJdbc;
    private static ExecutorService pool;

    private ParamTestKit kit;

    @BeforeAll
    static void createTables() {
        tables = ParamsItDb.create("race");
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
        // 拿“把 k 调大”当例子的用例很多：最小回补批量先放到 10，给 k 留出余地（见 withBackfillBatchHeadroom 的说明）
        kit = newKit(tables.effectiveStores(bizJdbc)).withBackfillBatchHeadroom();
    }

    /** 用例里每一轮重新清表：清完把最小回补批量的余地放回去。 */
    private void truncateForRound() {
        tables.truncate();
        kit.withBackfillBatchHeadroom();
    }

    /** 一个“应用实例”：自己的服务和生效任务，连同一套表。 */
    private static ParamTestKit newKit(EffectiveStores effective) {
        return new ParamTestKit(tables.changeStore(bizJdbc), effective, ParamsItDb.transaction(bizJdbc),
                ID_BLOCK.addAndGet(1_000_000L));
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
        return ParamTestKit.user(9_510_100L + i, "op_super_" + i, Role.OP_SUPER);
    }

    private ParamChange change(long id) {
        return kit.changes.find(id).orElseThrow();
    }

    private Optional<EffectiveContent> effective(String code) {
        return kit.effective.platform().find(PlatformParams.CHANGE_TYPE, code);
    }

    // ---------------------------------------------------------------- 并发复核同一条

    @Test
    void 八个人同时复核同一条_有通过有驳回_只有一个成_其余按状态不允许拒绝() throws Exception {
        for (int round = 0; round < 6; round++) {
            truncateForRound();
            kit.audit.clear();
            kit.events.clear();
            long id = kit.as(AUDITOR, () -> kit.service.submit(
                    kit.platform("disclosure.k", "6", kit.now().plusDays(2), 0))).change().changeId();

            List<Callable<?>> works = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                CurrentUser user = reviewer(i);
                boolean approve = i % 2 == 0;
                works.add(() -> kit.as(user, () -> approve ? kit.service.approve(id, "同意 " + user.account())
                        : kit.service.reject(id, "驳回 " + user.account())));
            }
            List<Outcome> outcomes = together(works);

            assertThat(outcomes.stream().filter(Outcome::ok)).as("第 " + round + " 轮成的个数").hasSize(1);
            assertThat(outcomes.stream().filter(outcome -> !outcome.ok()).map(Outcome::code))
                    .hasSize(THREADS - 1).containsOnly(CommonErrorCode.STATE_CONFLICT);
            int winner = 0;
            while (!outcomes.get(winner).ok()) {
                winner++;
            }
            // 库里记下的复核人、意见、状态都是成的那一个人的，没有被后来的人盖掉
            ParamChange after = change(id);
            assertThat(after.reviewer().id()).isEqualTo(reviewer(winner).userId());
            assertThat(after.reviewComment()).endsWith(reviewer(winner).account());
            assertThat(after.status()).isEqualTo(winner % 2 == 0 ? ParamChangeStatus.PENDING_EFFECTIVE
                    : ParamChangeStatus.REJECTED);
            // 事件只发了一次；留痕里成功的只有一条
            assertThat(kit.eventTypes().stream().filter(type -> type == ParamChangeEventType.APPROVED
                    || type == ParamChangeEventType.REJECTED)).hasSize(1);
            assertThat(kit.audit.rows().stream().filter(row -> row.outcome() == AuditOutcome.SUCCESS
                    && !row.event().summary().startsWith("提交"))).hasSize(1);
        }
    }

    @Test
    void 提交人和别人同时复核_提交人每一次都被拒绝_从来不会是他成() throws Exception {
        for (int round = 0; round < 6; round++) {
            truncateForRound();
            long id = kit.as(SUPER, () -> kit.service.submit(
                    kit.platform("disclosure.k", "6", kit.now().plusDays(2), 0))).change().changeId();
            List<Callable<?>> works = new ArrayList<>();
            // 四个线程都是提交人自己（两个通过两个驳回），另外四个是别人
            for (int i = 0; i < 4; i++) {
                boolean approve = i % 2 == 0;
                works.add(() -> kit.as(SUPER, () -> approve ? kit.service.approve(id, null)
                        : kit.service.reject(id, "x")));
            }
            for (int i = 0; i < 4; i++) {
                CurrentUser user = reviewer(i);
                works.add(() -> kit.as(user, () -> kit.service.approve(id, null)));
            }
            List<Outcome> outcomes = together(works);

            for (int i = 0; i < 4; i++) {
                assertThat(outcomes.get(i).ok()).as("提交人自己的第 " + i + " 次").isFalse();
                // 抢在别人前面时是“提交人不能复核”，落在后面时是“状态不允许”；哪一种都没有放行
                assertThat(outcomes.get(i).code()).isIn(ParamErrorCode.SELF_REVIEW_FORBIDDEN,
                        CommonErrorCode.STATE_CONFLICT);
            }
            assertThat(outcomes.subList(4, 8).stream().filter(Outcome::ok)).hasSize(1);
            ParamChange after = change(id);
            assertThat(after.status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
            assertThat(after.reviewer().id()).isNotEqualTo(SUPER.userId());
        }
    }

    // ---------------------------------------------------------------- 并发提交

    @Test
    void 八个人同时给同一个参数提交变更_只有一条进得去_其余按已有在途变更拒绝() throws Exception {
        List<Callable<?>> works = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            CurrentUser user = reviewer(i);
            String value = Integer.toString(6 + i % 3);
            works.add(() -> kit.as(user, () -> kit.service.submit(
                    kit.platform("disclosure.k", value, kit.now().plusDays(2), 0))));
        }
        List<Outcome> outcomes = together(works);

        assertThat(outcomes.stream().filter(Outcome::ok)).hasSize(1);
        assertThat(outcomes.stream().filter(outcome -> !outcome.ok()).map(Outcome::code))
                .containsOnly(ParamErrorCode.CHANGE_IN_FLIGHT);
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.change(), Integer.class)).isEqualTo(1);
        assertThat(kit.eventTypes()).containsExactly(ParamChangeEventType.SUBMITTED);
    }

    @Test
    void 八个人同时给八个不同的参数提交变更_都进得去_申请编号不重复而且连续() throws Exception {
        List<ParamDefinition> definitions = PlatformParams.ofGroup(ParamGroup.INGEST).subList(0, THREADS);
        List<Callable<?>> works = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            ParamDefinition definition = definitions.get(i);
            String value = Integer.toString(Integer.parseInt(definition.defaultValue()) + 1);
            // 接入参数不须复核：提交即生效，同时把“提交 + 生效”也并发了
            works.add(() -> kit.as(ParamTestKit.QUALITY, () -> kit.service.submit(
                    kit.platformNow(definition.code(), value))));
        }
        List<Outcome> outcomes = together(works);

        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome.ok()).isTrue());
        List<String> numbers = admin.queryForList("SELECT change_no FROM " + tables.change()
                + " ORDER BY change_no", String.class);
        List<String> expected = new ArrayList<>();
        for (int i = 1; i <= THREADS; i++) {
            expected.add(String.format("CHG-20261123-%02d", i));
        }
        assertThat(numbers).containsExactlyElementsOf(expected);
        for (ParamDefinition definition : definitions) {
            assertThat(effective(definition.code()).orElseThrow().versionNo()).isEqualTo(1);
        }
    }

    // ---------------------------------------------------------------- 多个实例同时生效

    @Test
    void 两个实例同时跑生效任务_每条变更只生效一次_版本号不跳不重() throws Exception {
        ParamTestKit other = newKit(tables.effectiveStores(bizJdbc));
        List<ParamDefinition> definitions = PlatformParams.ofGroup(ParamGroup.COMPLIANCE).stream()
                .filter(definition -> definition.max() != null && definition.min() != null
                        && definition.min().matches("\\d+")).toList().subList(0, 6);
        List<Long> ids = new ArrayList<>();
        for (ParamDefinition definition : definitions) {
            int next = Integer.parseInt(definition.defaultValue()) + 1;
            long id = kit.as(ParamTestKit.OPERATOR, () -> kit.service.submit(kit.platform(definition.code(),
                    Integer.toString(next), kit.now().plusDays(1), 0))).change().changeId();
            kit.as(SUPER, () -> kit.service.approve(id, null));
            ids.add(id);
        }
        LocalDateTime due = kit.now().plusDays(1);
        kit.clock.set(due);
        other.clock.set(due);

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

        assertThat(activated.stream().mapToInt(Integer::intValue).sum()).isEqualTo(ids.size());
        for (int i = 0; i < ids.size(); i++) {
            ParamChange after = change(ids.get(i));
            assertThat(after.status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
            assertThat(after.versionNo()).isEqualTo(1);
            EffectiveContent content = effective(definitions.get(i).code()).orElseThrow();
            assertThat(content.changeId()).isEqualTo(ids.get(i));
            assertThat(content.versionNo()).isEqualTo(1);
        }
        long activatedEvents = kit.eventTypes().stream().filter(type -> type == ParamChangeEventType.ACTIVATED)
                .count() + other.eventTypes().stream().filter(type -> type == ParamChangeEventType.ACTIVATED).count();
        assertThat(activatedEvents).isEqualTo(ids.size());
        // 再跑一轮什么都不做
        assertThat(kit.activator.activateDue() + other.activator.activateDue()).isZero();
    }

    /** 提交一条明天生效的“k 调到 6”，另一人复核通过，时钟还在提交那一刻。 */
    private long approvedForTomorrow(ParamTestKit other) {
        truncateForRound();
        kit.clock.set(ParamTestKit.START);
        other.clock.set(ParamTestKit.START);
        long id = kit.as(AUDITOR, () -> kit.service.submit(
                kit.platform("disclosure.k", "6", kit.now().plusDays(1), 0))).change().changeId();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        return id;
    }

    private void toEffectiveTime(ParamTestKit other) {
        kit.clock.set(ParamTestKit.START.plusDays(1));
        other.clock.set(ParamTestKit.START.plusDays(1));
    }

    @Test
    @Timeout(180)
    void 生效和复核通过撤销同时发生_只有一个成_库里的状态和生效的内容对得上() throws Exception {
        ParamTestKit other = newKit(tables.effectiveStores(bizJdbc));
        int activatedRounds = 0;
        for (int round = 0; round < 10; round++) {
            long id = approvedForTomorrow(other);
            // 撤销要另一人复核（OQ-294）：先由一个人申请，到了生效时间另一人复核通过和生效任务撞在一起
            kit.as(SUPER, () -> kit.service.cancel(id, "同时撤销"));
            assertThat(change(id).status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
            toEffectiveTime(other);

            boolean[] activated = new boolean[1];
            // 撤销比生效少几次读写，同时开始时总是撤销先到；让撤销一轮比一轮晚一点开始，两种先后都碰得到
            long cancelDelay = round * 6L;
            List<Outcome> outcomes = together(List.of(
                    () -> activated[0] = other.activator.activate(id),
                    () -> {
                        Thread.sleep(cancelDelay);
                        return kit.as(SUPER_2, () -> kit.service.approveCancel(id, "同意撤销"));
                    }));

            ParamChange after = change(id);
            assertThat(outcomes.get(0).ok()).isTrue();
            if (activated[0]) {
                activatedRounds++;
                assertThat(outcomes.get(1).code()).isEqualTo(CommonErrorCode.STATE_CONFLICT);
                assertThat(after.status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
                assertThat(after.withdrawnAt()).isNull();
                // 撤销申请随生效关闭，不算复核通过也不算驳回
                assertThat(after.cancelRequest().status()).isEqualTo(ParamCancelStatus.CLOSED);
                assertThat(after.cancelRequest().reviewer()).isNull();
                assertThat(effective("disclosure.k").orElseThrow().changeId()).isEqualTo(id);
            } else {
                assertThat(outcomes.get(1).ok()).isTrue();
                assertThat(after.status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
                assertThat(after.cancelRequest().status()).isEqualTo(ParamCancelStatus.APPROVED);
                assertThat(after.activatedAt()).isNull();
                assertThat(after.versionNo()).isNull();
                assertThat(effective("disclosure.k")).isEmpty();
            }
            assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.change()
                    + " WHERE in_flight_key IS NOT NULL", Integer.class)).isZero();
        }
        // 两种结局各出现几次不作要求，只记下来
        System.out.println("生效与复核通过撤销竞争 10 轮：生效赢 " + activatedRounds + " 轮，撤销赢 " + (10 - activatedRounds)
                + " 轮");
    }

    @Test
    @Timeout(180)
    void 生效和申请撤销同时发生_变更照常生效_撤销申请要么没提成要么随生效关闭() throws Exception {
        ParamTestKit other = newKit(tables.effectiveStores(bizJdbc));
        int closedRounds = 0;
        int lateRounds = 0;
        for (int round = 0; round < 10; round++) {
            long id = approvedForTomorrow(other);
            toEffectiveTime(other);

            boolean[] activated = new boolean[1];
            long activateDelay = round * 4L;
            List<Outcome> outcomes = together(List.of(
                    () -> {
                        Thread.sleep(activateDelay);
                        return activated[0] = other.activator.activate(id);
                    },
                    () -> kit.as(SUPER, () -> kit.service.cancel(id, "同时申请撤销"))));

            assertThat(outcomes.get(0).ok()).isTrue();
            if (!activated[0]) {
                // 生效任务读到的是待生效、动手时已经成了撤销待复核：这一次不动，下一轮照常生效（OQ-296）
                lateRounds++;
                assertThat(outcomes.get(1).ok()).isTrue();
                assertThat(change(id).status()).isEqualTo(ParamChangeStatus.CANCEL_REVIEW);
                assertThat(effective("disclosure.k")).isEmpty();
                assertThat(other.activator.activateDue()).isEqualTo(1);
            }
            ParamChange after = change(id);
            assertThat(after.status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
            assertThat(after.versionNo()).isEqualTo(1);
            assertThat(effective("disclosure.k").orElseThrow().changeId()).isEqualTo(id);
            if (outcomes.get(1).ok()) {
                closedRounds++;
                assertThat(after.cancelRequest().status()).isEqualTo(ParamCancelStatus.CLOSED);
                assertThat(after.cancelRequest().applicant().id()).isEqualTo(SUPER.userId());
            } else {
                assertThat(outcomes.get(1).code()).isEqualTo(CommonErrorCode.STATE_CONFLICT);
                assertThat(after.cancelRequest()).isNull();
            }
            // 生效以后撤销复核不了
            kit.rejected(SUPER_2, () -> kit.service.approveCancel(id, null), CommonErrorCode.STATE_CONFLICT);
        }
        System.out.println("生效与申请撤销竞争 10 轮：撤销申请提成了随后关闭 " + closedRounds + " 轮（其中生效任务让到下一轮 "
                + lateRounds + " 轮），没提成 " + (10 - closedRounds) + " 轮");
    }

    @Test
    @Timeout(180)
    void 八个人同时复核同一条撤销申请_有通过有驳回_只有一个成() throws Exception {
        for (int round = 0; round < 4; round++) {
            truncateForRound();
            kit.clock.set(ParamTestKit.START);
            long id = kit.as(AUDITOR, () -> kit.service.submit(
                    kit.platform("disclosure.k", "6", kit.now().plusDays(2), 0))).change().changeId();
            kit.as(SUPER, () -> kit.service.approve(id, null));
            kit.as(AUDITOR, () -> kit.service.cancel(id, "不调了"));

            List<Callable<?>> works = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                CurrentUser user = reviewer(i);
                boolean approve = i % 2 == 0;
                works.add(() -> kit.as(user, () -> approve ? kit.service.approveCancel(id, "同意 " + user.account())
                        : kit.service.rejectCancel(id, "驳回 " + user.account())));
            }
            List<Outcome> outcomes = together(works);

            assertThat(outcomes.stream().filter(Outcome::ok).count()).isEqualTo(1);
            assertThat(outcomes.stream().filter(outcome -> !outcome.ok()).map(Outcome::code))
                    .containsOnly(CommonErrorCode.STATE_CONFLICT);
            ParamChange after = change(id);
            ParamCancelRequest request = after.cancelRequest();
            assertThat(request.reviewer()).isNotNull();
            if (request.status() == ParamCancelStatus.APPROVED) {
                assertThat(after.status()).isEqualTo(ParamChangeStatus.WITHDRAWN);
                assertThat(request.comment()).isEqualTo("同意 " + request.reviewer().account());
            } else {
                assertThat(request.status()).isEqualTo(ParamCancelStatus.REJECTED);
                assertThat(after.status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
                assertThat(request.comment()).isEqualTo("驳回 " + request.reviewer().account());
            }
        }
    }

    // ---------------------------------------------------------------- 事务

    @Test
    void 生效到一半写不进生效表_整个事务回滚_变更还是待生效_下一轮再生效() {
        EffectiveStores real = tables.effectiveStores(bizJdbc);
        boolean[] failing = {true};
        ParamEffectiveStore flaky = new ParamEffectiveStore() {
            @Override
            public Optional<EffectiveContent> find(String paramType, String objectKey) {
                return real.platform().find(paramType, objectKey);
            }

            @Override
            public List<EffectiveContent> findAll(String paramType) {
                return real.platform().findAll(paramType);
            }

            @Override
            public void put(EffectiveContent content, LocalDateTime now) {
                real.platform().put(content, now);
                if (failing[0]) {
                    throw new IllegalStateException("写完生效表以后出错");
                }
            }
        };
        ParamTestKit broken = newKit(new EffectiveStores(flaky, real.rules()));
        long id = broken.as(AUDITOR, () -> broken.service.submit(
                broken.platform("disclosure.k", "6", broken.now().plusDays(1), 0))).change().changeId();
        broken.as(SUPER, () -> broken.service.approve(id, null));
        broken.clock.set(ParamTestKit.START.plusDays(1));

        assertThatThrownBy(() -> broken.activator.activate(id)).isInstanceOf(IllegalStateException.class);
        // 变更单的状态更新、生效表的那一行都回滚了
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(change(id).versionNo()).isNull();
        assertThat(effective("disclosure.k")).isEmpty();
        assertThat(broken.eventTypes()).doesNotContain(ParamChangeEventType.ACTIVATED);
        // 整轮的生效任务不因为这一条出错而中断
        assertThat(broken.activator.activateDue()).isZero();

        failing[0] = false;
        assertThat(broken.activator.activateDue()).isEqualTo(1);
        assertThat(change(id).status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(effective("disclosure.k").orElseThrow().value()).isEqualTo("6");
    }

    @Test
    void 新版本生效和旧版本被取代在同一个事务里_版本号连续() {
        long first = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "6"))).change()
                .changeId();
        kit.as(SUPER, () -> kit.service.approve(first, null));
        kit.clock.set(kit.now().plusHours(1));
        long second = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.k", "7"))).change()
                .changeId();
        kit.as(SUPER, () -> kit.service.approve(second, null));

        assertThat(change(first).status()).isEqualTo(ParamChangeStatus.SUPERSEDED);
        assertThat(change(first).supersededBy()).isEqualTo(second);
        assertThat(change(second).versionNo()).isEqualTo(2);
        assertThat(effective("disclosure.k").orElseThrow())
                .isEqualTo(new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.k", 2, "7", kit.now(), second));
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.change()
                + " WHERE status = 'EFFECTIVE' AND object_key = 'disclosure.k'", Integer.class)).isEqualTo(1);
    }
}
