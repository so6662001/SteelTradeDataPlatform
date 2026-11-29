package com.sdp.enterprise.status;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * 每隔一段时间补发一遍没发成的状态变更事件：应用在“状态已提交、事件还没发”之间停了，或者订阅方当时处理不了，靠它补上。
 *
 * <p>启动时不访问数据库（业务库暂时连不上不影响应用启动）；补发出错只打日志，下一轮再来。
 */
public final class SectorStatusRedispatcher implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(SectorStatusRedispatcher.class);

    private final SectorStatusEventDispatcher dispatcher;
    private final Duration interval;
    private ScheduledExecutorService executor;

    /**
     * @param interval 隔多久补发一遍；0（或者没有配）是不在这个应用里补发
     */
    public SectorStatusRedispatcher(SectorStatusEventDispatcher dispatcher, Duration interval) {
        this.dispatcher = dispatcher;
        this.interval = interval == null || interval.isNegative() ? Duration.ZERO : interval;
    }

    @Override
    public synchronized void start() {
        if (executor != null || interval.isZero()) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "sdp-enterprise-status-redispatch");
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
            int failed = dispatcher.redispatch();
            if (failed > 0) {
                log.warn("板块状态变更事件补发：还有 {} 家企业的事件没发成，下一轮再发", failed);
            }
        } catch (RuntimeException e) {
            log.error("板块状态变更事件补发出错，下一轮再试", e);
        }
    }
}
