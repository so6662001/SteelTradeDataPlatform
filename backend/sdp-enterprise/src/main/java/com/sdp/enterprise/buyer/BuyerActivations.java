package com.sdp.enterprise.buyer;

import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 把“一个购买主体成为有效的了”交给订阅方（{@link BuyerActivationListener}）。现在在事务里就等它提交以后再交，
 * 回滚了不交；不在事务里就马上交。订阅方抛的异常只记日志，不影响已经做完的改动，也不影响别的订阅方。
 */
public class BuyerActivations {

    /** 没有订阅方。服务没有被装配上回调点的时候用这个，什么都不做。 */
    public static final BuyerActivations NONE = new BuyerActivations(List::of);

    private static final Logger log = LoggerFactory.getLogger(BuyerActivations.class);

    private final Supplier<List<BuyerActivationListener>> listeners;

    public BuyerActivations(Supplier<List<BuyerActivationListener>> listeners) {
        this.listeners = listeners;
    }

    public void activated(long buyerId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deliver(buyerId);
                }
            });
        } else {
            deliver(buyerId);
        }
    }

    private void deliver(long buyerId) {
        for (BuyerActivationListener listener : listeners.get()) {
            try {
                listener.onBuyerActivated(buyerId);
            } catch (RuntimeException e) {
                log.error("购买主体成为有效以后的订阅方处理失败，这个回调不会重发。buyerId={} listener={}", buyerId,
                        listener.getClass().getName(), e);
            }
        }
    }
}
