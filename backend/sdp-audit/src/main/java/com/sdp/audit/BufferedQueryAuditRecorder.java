package com.sdp.audit;

import com.sdp.audit.AuditRows.Origin;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.audit.QueryAuditEntry;
import com.sdp.common.audit.QueryAuditRecorder;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.id.IdGenerator;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * 查询审计的实现：量大，先进内存里的缓冲，攒够一批或者到了时间由一个后台线程写进审计库，一批一个事务。
 *
 * <p>几件定死的事：
 * <ul>
 *   <li>缓冲有上限。审计库写不进去、缓冲堆满了，{@link #record} 抛 {@link AuditErrorCode#QUERY_AUDIT_UNAVAILABLE}，
 *       查询不给结果：不让“查了却没有留痕”的查询无限放行；</li>
 *   <li>一批写失败，原样留着下次再写。重写时遇到主键冲突，说明上一次其实写进去了，改成一行一行写，冲突的跳过；</li>
 *   <li>导出、定时发送的结果会离开平台，不进缓冲，当场写；</li>
 *   <li>正常停机时先把缓冲写完再停，停了以后再来的当场写。进程被强行杀掉会丢还在缓冲里的记录：
 *       最多是最近一个刷写间隔里的，加上当时因为审计库写不进去而积压的。</li>
 * </ul>
 *
 * <p>这个类自己打的日志只有条数和失败的类别，不打查询条件。
 */
public final class BufferedQueryAuditRecorder implements QueryAuditRecorder, SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(BufferedQueryAuditRecorder.class);

    /** 比 Web 服务器的优雅停机晚停：等在途的请求都结束了，再把缓冲写完。 */
    static final int PHASE = SmartLifecycle.DEFAULT_PHASE - 4096;

    private static final Duration STOP_WAIT = Duration.ofSeconds(20);

    private final IdGenerator ids;
    private final ChainedAppender<QueryAuditRow> appender;
    private final AuditRows rows;
    private final BlockingQueue<QueryAuditRow> buffer;
    private final int batchSize;
    private final long flushIntervalMillis;

    private final ReentrantLock flushLock = new ReentrantLock();
    private final Semaphore wakeUp = new Semaphore(0);
    /** 上一次没有写进去的那一批，只在拿着 flushLock 时读写。 */
    private List<QueryAuditRow> pending = new ArrayList<>();
    private boolean pendingRetried;

    private volatile boolean running;
    private volatile boolean stopped;
    private Thread flusher;

    public BufferedQueryAuditRecorder(IdGenerator ids, ChainedAppender<QueryAuditRow> appender, Clock clock,
            String appName, int bufferCapacity, int batchSize, Duration flushInterval) {
        if (bufferCapacity < 1 || batchSize < 1 || batchSize > AuditStore.MAX_ROWS || flushInterval.toMillis() < 1) {
            throw new IllegalArgumentException("查询审计的缓冲配置不对：容量至少 1，每批 1 到 " + AuditStore.MAX_ROWS
                    + " 行，刷写间隔至少 1 毫秒");
        }
        this.ids = ids;
        this.appender = appender;
        this.rows = new AuditRows(clock, appName);
        this.buffer = new ArrayBlockingQueue<>(bufferCapacity);
        this.batchSize = batchSize;
        this.flushIntervalMillis = flushInterval.toMillis();
    }

    @Override
    public void record(QueryAuditEntry entry) {
        if (entry.channel().leavesPlatform() || stopped) {
            recordNow(entry);
            return;
        }
        QueryAuditRow row = rowOf(entry);
        if (!buffer.offer(row)) {
            log.error("查询审计的缓冲满了，这一次查询不放行。缓冲里有 {} 条在等着写", buffer.size());
            throw new BizException(AuditErrorCode.QUERY_AUDIT_UNAVAILABLE);
        }
        if (stopped) {
            // 刚放进去就赶上停机：后台线程可能已经走了，自己写完再返回
            if (!flush()) {
                throw new BizException(AuditErrorCode.QUERY_AUDIT_UNAVAILABLE);
            }
        } else if (buffer.size() >= batchSize) {
            wakeUp.release();
        }
    }

    @Override
    public void recordNow(QueryAuditEntry entry) {
        QueryAuditRow row = rowOf(entry);
        try {
            appender.append(List.of(row));
        } catch (RuntimeException e) {
            log.error("查询审计没有写进去，这一次查询不放行。出口 {}，原因 {}", entry.channel(),
                    DefaultAuditLogger.describe(e));
            throw new BizException(AuditErrorCode.QUERY_AUDIT_UNAVAILABLE);
        }
    }

    private QueryAuditRow rowOf(QueryAuditEntry entry) {
        AuditActor actor = entry.actor() != null ? entry.actor()
                : AuditActors.current().orElseThrow(() -> new BizException(CommonErrorCode.UNAUTHENTICATED));
        long id;
        try {
            id = ids.nextId();
        } catch (RuntimeException e) {
            log.error("查询审计取不到行标识，这一次查询不放行。原因 {}", DefaultAuditLogger.describe(e));
            throw new BizException(AuditErrorCode.QUERY_AUDIT_UNAVAILABLE);
        }
        return rows.query(id, actor, entry, Origin.current());
    }

    /** 还在缓冲里等着写的条数（含上一次没有写进去的那一批）。 */
    public int backlog() {
        flushLock.lock();
        try {
            return buffer.size() + pending.size();
        } finally {
            flushLock.unlock();
        }
    }

    /**
     * 把缓冲里现有的都写进审计库。后台线程按时调用；停机时、测试里也直接调用。
     *
     * @return 都写进去了返回 true；有一批没有写进去（留着下次再写）返回 false
     */
    public boolean flush() {
        flushLock.lock();
        try {
            while (true) {
                if (pending.isEmpty()) {
                    buffer.drainTo(pending, batchSize);
                    pendingRetried = false;
                    if (pending.isEmpty()) {
                        return true;
                    }
                }
                if (!writePending()) {
                    return false;
                }
            }
        } finally {
            flushLock.unlock();
        }
    }

    private boolean writePending() {
        try {
            if (pendingRetried) {
                writeOneByOne();
            } else {
                appender.append(pending);
                pending = new ArrayList<>();
            }
            return true;
        } catch (RuntimeException e) {
            pendingRetried = true;
            log.error("查询审计有 {} 条没有写进去，留着下次再写。缓冲里还有 {} 条，原因 {}", pending.size(), buffer.size(),
                    DefaultAuditLogger.describe(e));
            return false;
        }
    }

    /**
     * 重写上一次失败的那一批。上一次有可能其实写进去了（提交了却没有收到答复），所以一行一行写，
     * 主键冲突的就是已经在审计库里的，跳过。
     */
    private void writeOneByOne() {
        int alreadyThere = 0;
        while (!pending.isEmpty()) {
            try {
                appender.append(List.of(pending.get(0)));
            } catch (AuditStoreException e) {
                if (!e.duplicateKey()) {
                    throw e;
                }
                alreadyThere++;
            }
            pending.remove(0);
        }
        if (alreadyThere > 0) {
            log.warn("重写查询审计时有 {} 条已经在审计库里，跳过", alreadyThere);
        }
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        stopped = false;
        flusher = new Thread(this::flushLoop, "sdp-query-audit-flush");
        flusher.setDaemon(true);
        flusher.start();
    }

    private void flushLoop() {
        while (running) {
            try {
                wakeUp.tryAcquire(flushIntervalMillis, TimeUnit.MILLISECONDS);
                wakeUp.drainPermits();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            try {
                flush();
            } catch (RuntimeException e) {
                log.error("查询审计的刷写出了意外，下一轮再试。原因 {}", e.getClass().getSimpleName());
            }
        }
    }

    /** 停机：不再收进缓冲（再来的当场写），等后台线程退出，再把剩下的写完。写不完的条数打进错误日志。 */
    @Override
    public synchronized void stop() {
        if (!running) {
            return;
        }
        stopped = true;
        running = false;
        wakeUp.release();
        try {
            flusher.join(STOP_WAIT.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        boolean done = false;
        for (int attempt = 0; attempt < 3 && !done; attempt++) {
            done = flush();
        }
        if (!done) {
            log.error("停机时还有 {} 条查询审计没有写进审计库，这些记录丢了", backlog());
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return PHASE;
    }
}
