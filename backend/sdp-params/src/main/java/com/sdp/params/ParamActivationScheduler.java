package com.sdp.params;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * 隔一会儿看一次有没有到了生效时间的变更（默认 30 秒，配置项 sdp.params.activation.interval）。只在业务后台里跑。
 *
 * <p>所以一条变更实际生效的时刻比填的生效时间最多晚一个间隔，不会早。业务后台有多个实例时每个实例都在看，
 * 靠 {@link ParamActivator} 里带条件的更新保证一条变更只生效一次，不需要选主。
 */
public final class ParamActivationScheduler implements SmartLifecycle {

    public static final Duration DEFAULT_INTERVAL = Duration.ofSeconds(30);

    private static final Logger log = LoggerFactory.getLogger(ParamActivationScheduler.class);

    private final ParamActivator activator;
    private final ParamNoticeDispatcher notices;
    private final Duration interval;
    private ScheduledExecutorService executor;

    public ParamActivationScheduler(ParamActivator activator, Duration interval) {
        this(activator, null, interval);
    }

    /** @param notices 每一轮顺带把没发出去的参数变更通知发掉；不发的传 null */
    public ParamActivationScheduler(ParamActivator activator, ParamNoticeDispatcher notices, Duration interval) {
        if (interval == null || interval.toMillis() < 1000 || interval.compareTo(Duration.ofMinutes(10)) > 0) {
            throw new IllegalArgumentException("生效任务的间隔（sdp.params.activation.interval）要在 1 秒到 10 分钟之间");
        }
        this.activator = activator;
        this.notices = notices;
        this.interval = interval;
    }

    @Override
    public synchronized void start() {
        if (executor != null) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "sdp-param-activation");
            thread.setDaemon(true);
            return thread;
        });
        // 启动以后马上看一次：停机期间到了时间的变更不用再等一个间隔
        executor.scheduleWithFixedDelay(this::tick, 0, interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public synchronized void stop() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    @Override
    public synchronized boolean isRunning() {
        return executor != null;
    }

    private void tick() {
        try {
            int activated = activator.activateDue();
            if (activated > 0) {
                log.info("这一轮有 {} 条参数变更到时间生效", activated);
            }
        } catch (RuntimeException e) {
            // 接住：定时任务里漏出去的异常会让后面的轮次都不再执行
            log.error("检查到时间生效的参数变更时出错，下一轮再试", e);
        }
        if (notices == null) {
            return;
        }
        try {
            int sent = notices.dispatchPending();
            if (sent > 0) {
                log.info("这一轮发完了 {} 条参数变更的通知", sent);
            }
        } catch (RuntimeException e) {
            log.error("发参数变更的通知时出错，下一轮再试", e);
        }
    }
}
