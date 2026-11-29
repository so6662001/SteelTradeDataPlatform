package com.sdp.params;

import com.sdp.common.params.event.ParamChangeEvent;
import com.sdp.common.params.event.ParamChangeEventType;
import java.time.LocalDateTime;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 发出参数与规则变更的领域事件。都在业务库的事务提交以后发：事务没成的事不通知。
 *
 * <p>每个事件写一行日志，再交给 Spring 的事件机制，给进程内想知道“参数变了”的代码用。
 * 接的一方出错不影响变更本身（变更已经做完了），只打错误日志；进程在这一刻停了，事件就没有了。
 * 所以<b>不能丢的事不要挂在这里</b>：PRD 08 第 8 节的两种通知（待复核、生效前公告）不走这里，
 * 走变更单上的标记和 {@link ParamNoticeDispatcher}。
 */
public final class ParamEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(ParamEventPublisher.class);

    private final Consumer<Object> sink;

    /** sink 一般是 {@code ApplicationEventPublisher::publishEvent}。 */
    public ParamEventPublisher(Consumer<Object> sink) {
        this.sink = sink;
    }

    /**
     * @param actorId 做这件事的人；系统做的为 null
     */
    public void publish(ParamChangeEventType type, ParamChange change, Long actorId, LocalDateTime occurredAt) {
        ParamChangeEvent event = new ParamChangeEvent(type, change.changeId(), change.changeNo(),
                change.paramType(), change.objectKey(), change.objectName(), change.submitter().id(), actorId,
                change.effectiveAt(), change.announceDays(), occurredAt);
        // 日志里不带变更的内容和原因
        log.info("参数变更事件 {}（{}）：申请编号 {}，{} {}，生效时间 {}，对应的通知事件：{}", type, type.label(),
                event.changeNo(), event.paramType(), event.objectKey(), event.effectiveAt(),
                type.notification() == null ? "PRD 08 第 8 节没有对应的事件" : type.notification());
        try {
            sink.accept(event);
        } catch (RuntimeException e) {
            log.error("参数变更事件 {} 的接收方出错，变更本身不受影响：申请编号 {}", type, event.changeNo(), e);
        }
    }
}
