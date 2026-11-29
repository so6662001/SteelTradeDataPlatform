package com.sdp.notify.dispatch;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * 定时跑投递和发送：应用里的一个线程，隔一阵看一次发件箱和发送队列。
 *
 * <p>没有用 XXL-Job：通知要在业务事务提交以后几秒内发出去，按秒轮询放在应用里更直接；任务调度平台现在也还没有接进来。
 * 多个实例都在轮询没有关系，每一行靠数据库里的抢占保证只处理一次（见 {@link NotifyDispatcher}、{@link NotifySender}）。
 */
public final class NotifyScheduler implements SmartLifecycle {

    /** 一轮里最多连着处理多少批，免得积压很多时一个线程长时间不让出来。 */
    private static final int MAX_BATCHES_PER_ROUND = 20;

    private static final Logger log = LoggerFactory.getLogger(NotifyScheduler.class);

    private final NotifyDispatcher dispatcher;
    private final NotifySender sender;
    private final Duration pollInterval;
    private final int dispatchBatchSize;
    private final int sendBatchSize;
    private ScheduledExecutorService executor;

    public NotifyScheduler(NotifyDispatcher dispatcher, NotifySender sender, Duration pollInterval,
            int dispatchBatchSize, int sendBatchSize) {
        this.dispatcher = dispatcher;
        this.sender = sender;
        this.pollInterval = pollInterval;
        this.dispatchBatchSize = dispatchBatchSize;
        this.sendBatchSize = sendBatchSize;
    }

    @Override
    public synchronized void start() {
        if (executor != null) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "sdp-notify");
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleWithFixedDelay(this::runRound, pollInterval.toMillis(), pollInterval.toMillis(),
                TimeUnit.MILLISECONDS);
        log.info("通知组件的投递和发送已启动，每 {} 看一次", pollInterval);
    }

    @Override
    public synchronized void stop() {
        if (executor == null) {
            return;
        }
        executor.shutdown();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        executor = null;
    }

    @Override
    public synchronized boolean isRunning() {
        return executor != null;
    }

    /** 跑一轮。任何错都只记日志：定时任务里抛出异常，后面的轮次就不再执行了。 */
    void runRound() {
        try {
            for (int i = 0; i < MAX_BATCHES_PER_ROUND; i++) {
                if (dispatcher.runOnce() < dispatchBatchSize) {
                    break;
                }
            }
        } catch (RuntimeException | Error e) {
            log.error("通知投递这一轮出错", e);
        }
        try {
            for (int i = 0; i < MAX_BATCHES_PER_ROUND; i++) {
                if (sender.runOnce() < sendBatchSize) {
                    break;
                }
            }
        } catch (RuntimeException | Error e) {
            log.error("通知发送这一轮出错", e);
        }
    }
}
