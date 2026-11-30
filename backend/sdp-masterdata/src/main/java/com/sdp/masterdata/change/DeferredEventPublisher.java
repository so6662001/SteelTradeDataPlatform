package com.sdp.masterdata.change;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 四个模块的改动入口做完自己的事务就发事件。在变更单里它们的事务并在整张单的事务里，这时候发，整张单后来回滚了，
 * 听的人已经照着没发生的事动过了。所以这里把事件留到整张单的事务提交以后再发；回滚（包括试做）就不发。
 * 不在事务里时马上发。
 */
final class DeferredEventPublisher implements ApplicationEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(DeferredEventPublisher.class);

    private final ApplicationEventPublisher delegate;

    DeferredEventPublisher(ApplicationEventPublisher delegate) {
        this.delegate = delegate;
    }

    @Override
    public void publishEvent(ApplicationEvent event) {
        publishEvent((Object) event);
    }

    @Override
    public void publishEvent(Object event) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            delegate.publishEvent(event);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    delegate.publishEvent(event);
                } catch (RuntimeException e) {
                    // 变更已经提交了：听的人出错不能让这次生效看起来没成，也不能挡住后面的事件
                    log.error("主数据变更已经生效，事件 {} 的处理出错", event.getClass().getSimpleName(), e);
                }
            }
        });
    }
}
