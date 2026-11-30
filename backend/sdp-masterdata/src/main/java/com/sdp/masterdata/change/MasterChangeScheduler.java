package com.sdp.masterdata.change;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * 隔一会儿看一次有没有到了生效日期的主数据变更，顺带把没发出去的通知发掉（默认 30 秒，配置项
 * sdp.masterdata.change.activation.interval）。只在业务后台里跑。
 *
 * <p>所以一张变更实际生效的时刻比生效日期的零点最多晚一个间隔，不会早。多个实例都在看，
 * 靠 {@link MasterChangeActivator} 里带条件的更新保证只生效一次，不需要选主。
 */
public final class MasterChangeScheduler implements SmartLifecycle {

    public static final Duration DEFAULT_INTERVAL = Duration.ofSeconds(30);

    private static final Logger log = LoggerFactory.getLogger(MasterChangeScheduler.class);

    private final MasterChangeActivator activator;
    private final MasterChangeNotifier notifier;
    private final Duration interval;
    private ScheduledExecutorService executor;

    public MasterChangeScheduler(MasterChangeActivator activator, MasterChangeNotifier notifier, Duration interval) {
        if (interval == null || interval.toMillis() < 1000 || interval.compareTo(Duration.ofMinutes(10)) > 0) {
            throw new IllegalArgumentException(
                    "生效任务的间隔（sdp.masterdata.change.activation.interval）要在 1 秒到 10 分钟之间");
        }
        this.activator = activator;
        this.notifier = notifier;
        this.interval = interval;
    }

    @Override
    public synchronized void start() {
        if (executor != null) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "sdp-master-change-activation");
            thread.setDaemon(true);
            return thread;
        });
        // 启动以后马上看一次：停机期间到了生效日期的变更不用再等一个间隔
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

    /** 一轮：出什么错都只记日志，下一轮照常。 */
    void tick() {
        try {
            activator.activateDue();
        } catch (RuntimeException e) {
            log.error("主数据变更的生效任务这一轮出错，下一轮再试", e);
        }
        try {
            notifier.dispatchPending();
        } catch (RuntimeException e) {
            log.error("主数据变更的通知这一轮没有发完，下一轮再试", e);
        }
    }
}
