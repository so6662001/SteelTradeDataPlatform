package com.sdp.common.notify;

import java.util.List;

/**
 * 发布通知事件。业务代码要通知人的时候只调这个接口，不关心发给谁、走哪个通道、失败了怎么重试。
 *
 * <p><b>和业务事务一起成败。</b>在业务库的事务里调用（{@code @Transactional(transactionManager = SdpDataSources.BIZ_TX)}
 * 或业务库的事务模板）：事务提交，通知一定会被处理，不会丢；事务回滚，通知不会发出去。
 * 不在事务里调用时，调用返回就算发布了。
 *
 * <p><b>同一件事只发一次。</b>每次发布要带幂等键：同一家企业、同一个发生日期、同一个事件、同一个幂等键，
 * 发布多少次都只发一遍（重试、消息重复消费、任务重跑都不会多发）。幂等键用业务上认得出“这件事”的标识拼出来，
 * 例如 {@code "order-" + orderId}、{@code "qual-" + applicationId + "-" + result}。
 *
 * <p><b>内容不合规就拒绝。</b>变量要和事件登记的一个不多、一个不少，不带数量、价格、金额
 * （{@link NotifyContentRules}）。不合规时抛 {@link NotifyErrorCode#PUBLISH_REJECTED}，业务事务跟着回滚：
 * 这是代码写错了，应当在测试里就发现。
 *
 * <p>哪些应用能发布：业务后台，以及对发件箱有插入权限的上游查询服务、下游业务服务、数据处理服务。
 * 开放接入网关、每日聚合服务对业务库没有写权限，现在不能发布，见 backend/README.md 的“通知组件”一节。
 */
public interface NotificationPublisher {

    /** 发布一个通知事件。 */
    void publish(NotificationRequest request);

    /**
     * 发布一批通知事件，一次最多 {@value #MAX_BATCH} 个。用在一件事要通知很多家企业的时候
     * （例如“披露参数将调整”要通知全部下游企业）：由业务代码列出每一家企业，各发布一个，分批调用这个方法。
     * 通知组件不知道“全部下游企业”“已签约的企业”是哪些。
     */
    void publishAll(List<NotificationRequest> requests);

    /** 一批最多多少个。 */
    int MAX_BATCH = 500;
}
