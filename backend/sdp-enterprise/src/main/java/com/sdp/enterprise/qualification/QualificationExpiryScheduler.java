package com.sdp.enterprise.qualification;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * 每隔一段时间跑一遍到期检查。间隔是 0 的应用不跑（默认不跑，由业务后台打开）。
 *
 * <p>启动时不访问数据库；出错只打日志，下一轮再来。
 */
public final class QualificationExpiryScheduler implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(QualificationExpiryScheduler.class);

    private final QualificationExpiryJob job;
    private final Duration interval;
    private ScheduledExecutorService executor;

    public QualificationExpiryScheduler(QualificationExpiryJob job, Duration interval) {
        this.job = job;
        this.interval = interval == null || interval.isNegative() ? Duration.ZERO : interval;
    }

    @Override
    public synchronized void start() {
        if (executor != null || interval.isZero()) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "sdp-qualification-expiry-check");
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleWithFixedDelay(this::runOnce, interval.toMillis(), interval.toMillis(),
                TimeUnit.MILLISECONDS);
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

    private void runOnce() {
        try {
            QualificationExpiryJob.Result result = job.runOnce();
            if (result.expired() > 0 || result.reminded() > 0) {
                log.info("厂家资格到期检查：改为已到期 {} 份，发即将到期提醒 {} 份", result.expired(), result.reminded());
            }
        } catch (RuntimeException e) {
            log.error("厂家资格到期检查出错，下一轮再试", e);
        }
    }
}
