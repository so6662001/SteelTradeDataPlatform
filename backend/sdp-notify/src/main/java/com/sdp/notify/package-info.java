/**
 * 通知组件的实现（T-M0-11）。业务代码不直接用这里的类：发布通知用 {@code com.sdp.common.notify.NotificationPublisher}。
 *
 * <p>一个通知事件怎么走：
 * <ol>
 *   <li>发布：{@code publish} 在业务库的当前事务里往发件箱 notify_outbox 写一行。业务事务提交，这一行就在；回滚就没有。</li>
 *   <li>投递（只在业务后台跑）：{@code dispatch.NotifyDispatcher} 取发件箱里到期的行，找接收人、按模板写好内容，
 *       在一个事务里删掉发件箱的行、写事件记录、发送记录、站内信，外部通道要发的放进发送队列。</li>
 *   <li>发送（只在业务后台跑）：{@code dispatch.NotifySender} 取发送队列里到期的行，调通知端口；
 *       失败按退避重试，每一次都记一行尝试。</li>
 * </ol>
 *
 * <p>访问数据库的代码都在 {@code persistence.biz} 里，表在业务库 sdp_biz。说明见 backend/README.md 的“通知组件”一节。
 */
package com.sdp.notify;
