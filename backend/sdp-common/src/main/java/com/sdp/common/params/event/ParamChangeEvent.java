package com.sdp.common.params.event;

import java.time.LocalDateTime;

/**
 * 一条参数或规则的变更发生了什么。在业务库的事务提交以后，由 sdp-params 用 Spring 的事件机制发出
 * （{@code ApplicationEventPublisher}）；要接通知的地方写一个 {@code @EventListener} 接这个类型。
 *
 * <p>事件里不带变更的内容：通知的正文要写什么，接的一方按变更标识去查。
 *
 * @param type        发生了什么
 * @param changeId    变更标识
 * @param changeNo    申请编号
 * @param paramType   变更类型编码
 * @param objectKey   对象键
 * @param objectName  对象的名称
 * @param submitterId 提交人的用户标识
 * @param actorId     做这件事的人的用户标识；系统做的（到时间生效）为 null
 * @param effectiveAt 生效时间；还没有定时为 null
 * @param announceDays 提前公告的天数
 * @param occurredAt  发生的时间
 */
public record ParamChangeEvent(ParamChangeEventType type, long changeId, String changeNo, String paramType,
        String objectKey, String objectName, long submitterId, Long actorId, LocalDateTime effectiveAt,
        int announceDays, LocalDateTime occurredAt) {
}
