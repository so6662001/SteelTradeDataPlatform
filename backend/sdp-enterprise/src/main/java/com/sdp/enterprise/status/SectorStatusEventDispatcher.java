package com.sdp.enterprise.status;

import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 把发件箱里的状态变更事件交给订阅方。
 *
 * <p>保证的是：状态改成了，事件一定在发件箱里（和状态同一个事务），早晚发出去；状态没改成，发件箱里没有，也就不会发。
 * 交付是至少一次；同一家企业按版本号从小到大，前一个没发成就不发后一个。
 *
 * <p>几个实例同时运行时靠“占用”互相让开：占到的那个去发，占用期内别人不碰；发的那个中途死了，占用过期以后别人接着发。
 */
public final class SectorStatusEventDispatcher {

    private static final Logger log = LoggerFactory.getLogger(SectorStatusEventDispatcher.class);
    private static final int BATCH = 20;
    private static final int ENTERPRISE_PAGE = 100;

    private final SectorStatusEventStore store;
    private final Supplier<List<SectorStatusListener>> listeners;
    private final TransactionOperations ownTransaction;
    private final Duration claimTimeout;

    /**
     * @param listeners      订阅方。每次发的时候现取，避免订阅方和这个类互相依赖时取不到
     * @param bizTransaction 业务库的事务模板
     * @param claimTimeout   占用多久。要比订阅方处理一个事件的时间长，否则会重复交付
     */
    public SectorStatusEventDispatcher(SectorStatusEventStore store, Supplier<List<SectorStatusListener>> listeners,
            TransactionTemplate bizTransaction, Duration claimTimeout) {
        this.store = store;
        this.listeners = listeners;
        // 可能是在别人的事务刚提交完、连接还没放开的时候被调用：这里的每一步都要用自己的事务，否则写了不会提交
        TransactionTemplate own = new TransactionTemplate(bizTransaction.getTransactionManager());
        own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.ownTransaction = own;
        this.claimTimeout = claimTimeout;
    }

    /**
     * 状态改完以后调用：现在没有事务就马上发；在事务里就等它提交以后发，回滚了不发。
     * 发不成不抛异常（状态已经改了，不能因为订阅方的问题让调用方以为没改成），留给补发。
     */
    public void dispatchAfterCommit(long enterpriseId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatchQuietly(enterpriseId);
                }
            });
        } else {
            dispatchQuietly(enterpriseId);
        }
    }

    /**
     * 把一家企业待发出的事件按顺序发出去。
     *
     * @return 这家企业现在没有待发出的事件了返回 true；有一个没发成或者别人正在发，返回 false
     */
    public boolean dispatchPending(long enterpriseId) {
        while (true) {
            List<SectorStatusChangedEvent> pending = ownTransaction.execute(
                    tx -> store.pendingOf(enterpriseId, BATCH));
            if (pending == null || pending.isEmpty()) {
                return true;
            }
            for (SectorStatusChangedEvent event : pending) {
                if (!deliver(event)) {
                    return false;
                }
            }
        }
    }

    /**
     * 补发：把所有企业待发出的事件发一遍。
     *
     * @return 这一遍里还有没发成的企业数
     */
    public int redispatch() {
        int failed = 0;
        long after = 0;
        while (true) {
            long from = after;
            List<Long> enterprises = ownTransaction.execute(tx -> store.enterprisesWithPending(from, ENTERPRISE_PAGE));
            if (enterprises == null || enterprises.isEmpty()) {
                return failed;
            }
            for (long enterpriseId : enterprises) {
                if (!dispatchQuietly(enterpriseId)) {
                    failed++;
                }
            }
            after = enterprises.get(enterprises.size() - 1);
        }
    }

    private boolean dispatchQuietly(long enterpriseId) {
        try {
            return dispatchPending(enterpriseId);
        } catch (RuntimeException e) {
            log.error("板块状态变更事件没有发出去，等补发。enterpriseId={}", enterpriseId, e);
            return false;
        }
    }

    private boolean deliver(SectorStatusChangedEvent event) {
        long enterpriseId = event.enterpriseId();
        long version = event.statusVersion();
        Boolean claimed = ownTransaction.execute(tx -> store.claim(enterpriseId, version, claimTimeout));
        if (!Boolean.TRUE.equals(claimed)) {
            return false;
        }
        try {
            for (SectorStatusListener listener : listeners.get()) {
                listener.onSectorStatusChanged(event);
            }
        } catch (RuntimeException e) {
            log.error("板块状态变更事件有订阅方没处理成，等补发。enterpriseId={} statusVersion={} eventId={}",
                    enterpriseId, version, event.eventId(), e);
            ownTransaction.executeWithoutResult(tx -> store.release(enterpriseId, version));
            return false;
        }
        ownTransaction.executeWithoutResult(tx -> store.markDispatched(enterpriseId, version));
        return true;
    }
}
