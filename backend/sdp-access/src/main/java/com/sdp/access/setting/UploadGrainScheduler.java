package com.sdp.access.setting;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * 每隔一段时间看一遍有没有到了生效业务日期的粒度切换（照 AccessRotationScheduler 的做法）。
 *
 * <p>只在配置了 sdp.access.setting.activate-interval 的应用里跑（业务后台服务）。不选主：见 {@link UploadGrainActivator}。
 */
public class UploadGrainScheduler implements SmartLifecycle {

    static final int BATCH = 200;

    private static final Logger log = LoggerFactory.getLogger(UploadGrainScheduler.class);

    private final UploadGrainActivator activator;
    private final Duration interval;
    private volatile ScheduledExecutorService executor;

    public UploadGrainScheduler(UploadGrainActivator activator, Duration interval) {
        if (interval == null || interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("间隔要大于 0");
        }
        this.activator = activator;
        this.interval = interval;
    }

    @Override
    public void start() {
        ScheduledExecutorService created = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "sdp-upload-grain-activate");
            thread.setDaemon(true);
            return thread;
        });
        created.scheduleWithFixedDelay(this::tick, interval.toMillis(), interval.toMillis(), TimeUnit.MILLISECONDS);
        executor = created;
    }

    void tick() {
        try {
            // 一轮没做完的（正好凑满一批）接着做，免得积压的要等很多轮
            int activated;
            do {
                activated = activator.activateDue(BATCH);
            } while (activated == BATCH);
        } catch (RuntimeException e) {
            log.warn("粒度切换到期生效的检查这一轮没有做成，下一轮再试。原因={}", e.getClass().getSimpleName());
        }
    }

    @Override
    public void stop() {
        ScheduledExecutorService current = executor;
        executor = null;
        if (current != null) {
            current.shutdownNow();
        }
    }

    @Override
    public boolean isRunning() {
        return executor != null;
    }
}
