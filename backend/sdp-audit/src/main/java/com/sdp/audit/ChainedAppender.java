package com.sdp.audit;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;

/**
 * 给要写的行排上摘要链，再交给 {@link AuditStore} 写进审计库。一张表一个。
 *
 * <p>“算摘要、写库、推进链”在一把锁里做：同一个实例对同一张表的写入是一行接一行的，链才不会分叉。
 * 写库成功了才推进；写库失败（包括不知道成没成）就丢开这条链，下一次写入另起一条，
 * 这样审计库里每条链都是连续的，校验时不会把一次失败的写入误报成“中间缺行”。
 *
 * <p>等锁超过给定的时间按写入失败处理，不让业务线程一直等下去。
 */
public final class ChainedAppender<T> {

    /** 算一行的摘要。 */
    @FunctionalInterface
    public interface Digester<T> {

        String digest(T row, long chainId, long chainSeq, String prevDigest);
    }

    private final ReentrantLock lock = new ReentrantLock();
    private final LongSupplier chainIds;
    private final Digester<T> digester;
    private final AuditStore<T> store;
    private final long lockWaitNanos;

    private boolean chainOpen;
    private long chainId;
    private long chainSeq;
    private String lastDigest;

    /**
     * @param chainIds 生成链标识（雪花标识）
     * @param lockWait 等锁最多等多久
     */
    public ChainedAppender(LongSupplier chainIds, Digester<T> digester, AuditStore<T> store, Duration lockWait) {
        this.chainIds = chainIds;
        this.digester = digester;
        this.store = store;
        this.lockWaitNanos = lockWait.toNanos();
    }

    /**
     * 追加一批行，整批成功或者整批失败。写不进去抛 {@link AuditStoreException}。
     */
    public void append(List<T> rows) {
        if (rows.isEmpty()) {
            return;
        }
        if (rows.size() > AuditStore.MAX_ROWS) {
            throw new IllegalArgumentException("一次最多追加 " + AuditStore.MAX_ROWS + " 行");
        }
        acquire();
        try {
            if (!chainOpen) {
                chainId = chainIds.getAsLong();
                chainSeq = 0;
                lastDigest = AuditDigest.GENESIS;
                chainOpen = true;
            }
            long seq = chainSeq;
            String previous = lastDigest;
            List<Stamped<T>> stamped = new ArrayList<>(rows.size());
            for (T row : rows) {
                seq++;
                String digest = digester.digest(row, chainId, seq, previous);
                stamped.add(new Stamped<>(row, new ChainStamp(chainId, seq, previous, digest, AuditDigest.VERSION)));
                previous = digest;
            }
            try {
                store.append(stamped);
            } catch (RuntimeException e) {
                chainOpen = false;
                throw e;
            }
            chainSeq = seq;
            lastDigest = previous;
        } finally {
            lock.unlock();
        }
    }

    private void acquire() {
        try {
            if (!lock.tryLock(lockWaitNanos, TimeUnit.NANOSECONDS)) {
                throw new AuditStoreException(false, "等审计写入的锁超时");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuditStoreException(false, "等审计写入的锁时线程被中断");
        }
    }
}
