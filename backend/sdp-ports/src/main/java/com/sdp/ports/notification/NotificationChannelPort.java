package com.sdp.ports.notification;

import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.InboundNotification;

/**
 * 通知通道端口：通过货袋子的站内信、短信、邮件、微信通道发通知（INT-08、INT-15、US-S14、PRD 08 第 8 节）。
 *
 * <p>这个端口只管“把一条按模板写好的消息从某个通道发给某个接收人”。通知事件、接收角色、默认通道、模板内容、
 * 失败重试、发送记录由通知组件（T-M0-11）负责；邀请的重发次数上限、催办频率上限这些业务参数也在业务模块里。
 *
 * <p><b>兜底</b>（PRD 09 第 3 节）：货袋子的短信通道可能不支持向尚未注册的手机号发送（Q-25 未答复）。
 * {@link #capabilities()} 的 {@code smsToUnregisteredMobile} 为 false 时，向 {@link ExternalMobile} 发送报
 * {@link PortErrorCode#EXTERNAL_RECIPIENT_NOT_SUPPORTED}；邀请功能这时只提供邀请链接、邀请码和二维码，
 * 由厂家自行转发。业务代码应当先看 capabilities()，在页面上不给出“平台发送短信”的选项。
 *
 * <p>发送记录的状态和允许的转换：
 * <pre>
 * 已受理 ACCEPTED ──通道回执──▶ 已送达 DELIVERED（终态）
 *                 ──通道回执──▶ 发送失败 FAILED（终态）
 * </pre>
 * 发送时也可能直接得到已送达或发送失败。终态不再变化。
 *
 * <p>规则：
 * <ul>
 *   <li>发送是幂等的：同一个幂等键再发一次，不会真的再发一条，也不重复占用频率额度，返回同一条发送记录。</li>
 *   <li>通道没有开通报 {@link PortErrorCode#NOTIFICATION_CHANNEL_NOT_SUPPORTED}。</li>
 *   <li>只能用报备过的固定模板，模板不存在报 {@link PortErrorCode#NOTIFICATION_TEMPLATE_NOT_FOUND}。
 *       邀请短信用固定模板（INT-15、16.4），业务代码不能传自由文本。</li>
 *   <li>通道的频率上限超了报 {@link PortErrorCode#NOTIFICATION_RATE_LIMITED}，这条消息没有发出。</li>
 *   <li>模板参数不携带单家企业的数量信息，给厂家的通知不透露下游的上传条件、缺报原因、申报材料
 *       （PRD 08 第 8 节）。端口检查不了内容，这条由通知组件保证。</li>
 *   <li>对方拒绝后不再向其发送该厂家的邀请短信（SM-18）：按邀请方区分，由邀请模块在调用前判断。
 *       接收人在通道一侧退订的，发送结果是失败，原因为已退订。</li>
 * </ul>
 */
public interface NotificationChannelPort {

    /** 货袋子开通了哪些通道、能不能向未注册的联系人发送。 */
    NotificationCapabilities capabilities();

    /** 发一条通知。幂等。 */
    Delivery send(SendNotificationCommand command);

    /**
     * 查一条发送记录的最新状态。
     *
     * @throws com.sdp.common.error.BizException 不存在报 {@link PortErrorCode#DELIVERY_NOT_FOUND}
     */
    Delivery queryDelivery(String deliveryId);

    /**
     * 处理货袋子推来的发送状态回执（INT-15“发送状态回传”）：验证来源，返回发送记录的最新状态。
     * 重复送达返回同样的结果。验证不过报 {@link PortErrorCode#CALLBACK_VERIFICATION_FAILED}。
     * 回执的 HTTP 入口由通知组件的任务写。
     */
    Delivery handleDeliveryNotification(InboundNotification notification);
}
