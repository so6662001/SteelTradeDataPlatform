package com.sdp.enterprise.listing;

import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 把上架情况的变更交给订阅方（{@link ListingEventListener}）。在改动的事务提交以后调用；
 * 订阅方抛的异常只打日志，不影响已经提交的改动，也不影响别的订阅方。
 */
public class ListingEvents {

    private static final Logger log = LoggerFactory.getLogger(ListingEvents.class);

    private final Supplier<List<ListingEventListener>> listeners;

    public ListingEvents(Supplier<List<ListingEventListener>> listeners) {
        this.listeners = listeners;
    }

    public void publish(ListingChange change) {
        if (change == null) {
            return;
        }
        for (ListingEventListener listener : listeners.get()) {
            try {
                listener.onListingChanged(change);
            } catch (RuntimeException e) {
                log.error("上架变更的订阅方处理失败，这个事件不会重发。enterpriseId={} changeId={} listener={}",
                        change.enterpriseId(), change.changeId(), listener.getClass().getName(), e);
            }
        }
    }
}
