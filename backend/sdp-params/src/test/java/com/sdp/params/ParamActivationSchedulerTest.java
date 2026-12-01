package com.sdp.params;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.SUPER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.params.PlatformParams;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * 生效任务的定时调度：真的起线程，间隔用允许的最短值（1 秒），所以这几个测试各要等一两秒。
 * 生效本身的规则在 {@link ParamActivationTest}，这里只看“隔一会儿看一次”这件事靠不靠得住。
 */
class ParamActivationSchedulerTest {

    private static final Duration SHORTEST = Duration.ofSeconds(1);
    private static final long WAIT_MILLIS = 5_000;

    /** 拿“把 k 调大”当例子的用例很多：最小回补批量先放到 10，给 k 留出余地（见 withBackfillBatchHeadroom 的说明）。 */
    private final ParamTestKit kit = new ParamTestKit().withBackfillBatchHeadroom();
    private ParamActivationScheduler scheduler;

    @AfterEach
    void stop() {
        if (scheduler != null) {
            scheduler.stop();
        }
    }

    private long approved(String value, LocalDateTime effectiveAt) {
        long id = kit.as(AUDITOR, () -> kit.service.submit(
                kit.platform("disclosure.k", value, effectiveAt, null))).change().changeId();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        return id;
    }

    private ParamChangeStatus statusOf(long id) {
        return kit.changes.find(id).orElseThrow().status();
    }

    private static void await(String what, java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + WAIT_MILLIS;
        while (!condition.getAsBoolean()) {
            assertThat(System.currentTimeMillis()).as("等了 " + WAIT_MILLIS + " 毫秒还没有：" + what).isLessThan(deadline);
            Thread.sleep(20);
        }
    }

    @Test
    void 启动以后马上看一次_停机期间到了时间的变更不用再等一个间隔() throws InterruptedException {
        long id = approved("6", kit.now().plusDays(1));
        kit.clock.advance(Duration.ofDays(1));

        // 间隔取最长的 10 分钟：这条变更只可能是启动时的那一次生效的
        scheduler = new ParamActivationScheduler(kit.activator, Duration.ofMinutes(10));
        assertThat(scheduler.isRunning()).isFalse();
        scheduler.start();
        assertThat(scheduler.isRunning()).isTrue();

        await("启动时的那一轮让到时间的变更生效", () -> statusOf(id) == ParamChangeStatus.EFFECTIVE);
        assertThat(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, "disclosure.k").orElseThrow().value())
                .isEqualTo("6");
    }

    @Test
    void 没到时间的不动_到了时间以后下一轮生效() throws InterruptedException {
        long id = approved("6", kit.now().plusDays(1));
        scheduler = new ParamActivationScheduler(kit.activator, SHORTEST);
        scheduler.start();

        // 等过两轮，没到时间的还是待生效
        Thread.sleep(SHORTEST.toMillis() * 2 + 300);
        assertThat(statusOf(id)).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, "disclosure.k")).isEmpty();

        kit.clock.advance(Duration.ofDays(1));
        await("到时间以后的下一轮让它生效", () -> statusOf(id) == ParamChangeStatus.EFFECTIVE);
    }

    @Test
    void 一轮出了错_后面的轮次照常跑() throws InterruptedException {
        AtomicInteger rounds = new AtomicInteger();
        ParamChangeStore real = new InMemoryParamChangeStore();
        // 第一次找到时间的变更时出错，别的照常
        ParamChangeStore failingFirst = (ParamChangeStore) Proxy.newProxyInstance(
                ParamChangeStore.class.getClassLoader(), new Class<?>[] {ParamChangeStore.class}, (proxy, method, args) -> {
                    if (method.getName().equals("findDue") && rounds.incrementAndGet() == 1) {
                        throw new IllegalStateException("测试故意制造的：这一轮读不到库");
                    }
                    try {
                        return method.invoke(real, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        ParamTestKit failing = new ParamTestKit(failingFirst,
                new EffectiveStores(new InMemoryParamEffectiveStore(), new InMemoryParamEffectiveStore()),
                ParamTestKit.noTransaction(), 2000L).withBackfillBatchHeadroom();
        long id = failing.as(AUDITOR, () -> failing.service.submit(
                failing.platform("disclosure.k", "6", failing.now().plusDays(1), null))).change().changeId();
        failing.as(SUPER, () -> failing.service.approve(id, null));
        failing.clock.advance(Duration.ofDays(1));

        scheduler = new ParamActivationScheduler(failing.activator, SHORTEST);
        scheduler.start();

        await("第一轮出错以后，后面的轮次让它生效",
                () -> failing.changes.find(id).orElseThrow().status() == ParamChangeStatus.EFFECTIVE);
        assertThat(rounds.get()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void 停了以后不再看_重复启动和重复停止都不出错() throws InterruptedException {
        scheduler = new ParamActivationScheduler(kit.activator, SHORTEST);
        scheduler.start();
        scheduler.start();
        scheduler.stop();
        scheduler.stop();
        assertThat(scheduler.isRunning()).isFalse();

        long id = approved("6", kit.now().plusDays(1));
        kit.clock.advance(Duration.ofDays(1));
        Thread.sleep(SHORTEST.toMillis() + 300);
        assertThat(statusOf(id)).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
    }

    @Test
    void 间隔只能配在一秒到十分钟之间() {
        for (Duration bad : new Duration[] {null, Duration.ZERO, Duration.ofMillis(999), Duration.ofMinutes(10).plusMillis(1),
                Duration.ofSeconds(-1)}) {
            assertThatThrownBy(() -> new ParamActivationScheduler(kit.activator, bad))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("sdp.params.activation.interval");
        }
        new ParamActivationScheduler(kit.activator, SHORTEST);
        new ParamActivationScheduler(kit.activator, Duration.ofMinutes(10));
        assertThat(ParamActivationScheduler.DEFAULT_INTERVAL).isEqualTo(Duration.ofSeconds(30));
    }
}
