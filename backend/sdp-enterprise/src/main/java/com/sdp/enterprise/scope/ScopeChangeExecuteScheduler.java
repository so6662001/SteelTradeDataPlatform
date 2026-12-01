package com.sdp.enterprise.scope;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * 隔一段时间跑一遍“到生效日执行范围变更”。间隔是 0 时不跑：只让业务后台跑，别的应用不配。
 * 几个实例同时跑没有关系，一张变更单只有一个实例改得动。
 */
public class ScopeChangeExecuteScheduler implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(ScopeChangeExecuteScheduler.class);

    private final ScopeChangeExecutor executor;
    private final Duration interval;
    private ScheduledExecutorService timer;

    public ScopeChangeExecuteScheduler(ScopeChangeExecutor executor, Duration interval) {
        this.executor = executor;
        this.interval = interval == null || interval.isNegative() ? Duration.ZERO : interval;
    }

    @Override
    public synchronized void start() {
        if (timer != null || interval.isZero()) {
            return;
        }
        timer = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "sdp-scope-change-execute");
            thread.setDaemon(true);
            return thread;
        });
        timer.scheduleWithFixedDelay(this::runOnce, interval.toMillis(), interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public synchronized void stop() {
        if (timer != null) {
            timer.shutdownNow();
            timer = null;
        }
    }

    @Override
    public synchronized boolean isRunning() {
        return timer != null;
    }

    private void runOnce() {
        try {
            int executed = executor.executeDue();
            if (executed > 0) {
                log.info("范围变更执行：到生效日执行了 {} 张", executed);
            }
        } catch (RuntimeException e) {
            log.error("范围变更执行出错，下一轮再试", e);
        }
    }
}
