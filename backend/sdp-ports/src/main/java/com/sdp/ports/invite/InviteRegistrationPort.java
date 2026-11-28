package com.sdp.ports.invite;

import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.InboundNotification;
import java.time.Instant;
import java.util.List;

/**
 * 邀请注册端口：把本板块的邀请链接、邀请码接到货袋子的注册和企业认证流程上，注册完成后带出是凭哪个邀请来的
 * （INT-16、UP-83、SQ-11“注册完成，带出邀请方”）。
 *
 * <p>分工：邀请记录、邀请状态（SM-18）、带动关系（SM-19）、重发次数、谁邀请了谁，都由本板块的渠道带动模块维护。
 * 这个端口只做一件事：把一个“邀请凭据”（专属链接里的一次性令牌，或邀请方级的邀请码）登记到货袋子的注册流程，
 * 拿到带着这个凭据的注册入口地址；有企业凭它完成注册认证后，货袋子告诉本板块“哪个凭据、哪家企业”。
 * 凭据对应哪个邀请方，由本板块自己查，不告诉货袋子；被邀请人的姓名、手机号也不经过这个端口。
 *
 * <p><b>兜底</b>：货袋子没有邀请注册机制时（Q-25 未答复），{@link #availability()} 返回
 * {@link PortAvailability#NOT_PROVIDED}，其余方法一律报 {@link PortErrorCode#CAPABILITY_NOT_PROVIDED}。
 * 这时邀请链接指向本板块自己的落地页，对方在货袋子注册认证后回到落地页（或填写邀请码），由本板块自己关联邀请方。
 *
 * <p>邀请凭据的状态和允许的转换：
 * <pre>
 * 有效 ACTIVE ──专属链接被用来完成注册──▶ 已使用 USED（终态；邀请码可以多次使用，不会变成已使用）
 *             ──到有效期──▶ 已过期 EXPIRED ──延长有效期（重发）──▶ 有效
 * 有效、已过期 ──撤回或作废──▶ 已作废 REVOKED（终态）
 * </pre>
 * 其余转换都不允许：已作废的不能延期、不能用来注册；已使用的专属链接不能再用、不能撤回、不能延期；
 * 已过期的不能用来注册。
 *
 * <p>规则：
 * <ul>
 *   <li>登记是幂等的，用幂等键；同一个凭据用另一个幂等键、同样的内容再登记，也返回原来的结果。</li>
 *   <li>专属链接是一次性的，并有有效期（SEC-13）。</li>
 *   <li>邀请码作废后，已经凭它完成注册的企业不受影响（原型“厂家级邀请码与二维码”弹窗）。</li>
 *   <li>二维码承载的内容就是注册入口地址，图片由前端生成，端口不产生图片。</li>
 * </ul>
 */
public interface InviteRegistrationPort {

    /** 货袋子有没有提供邀请注册机制。业务代码先看这个值。 */
    PortAvailability availability();

    /** 把一个邀请凭据登记到货袋子的注册流程，得到注册入口地址。幂等。 */
    InviteEntry registerInvite(RegisterInviteCommand command);

    /**
     * 查邀请凭据的最新状态。到了有效期的，查到的是已过期。
     *
     * @throws com.sdp.common.error.BizException 不存在报 {@link PortErrorCode#INVITE_NOT_FOUND}
     */
    InviteEntry queryInvite(String inviteRef);

    /**
     * 延长有效期（重发邀请时“重新计 30 天”）。有效或已过期的可以延；已作废的报
     * {@link PortErrorCode#INVITE_REVOKED}，已使用的报 {@link PortErrorCode#INVITE_ALREADY_USED}。
     * 同一个新有效期重复设置，结果相同。
     */
    InviteEntry extendValidity(String inviteRef, Instant newExpireAt);

    /**
     * 撤回或作废：注册入口立即失效。已作废的再作废原样返回；已使用的专属链接报
     * {@link PortErrorCode#INVITE_ALREADY_USED}。
     */
    InviteEntry revokeInvite(String inviteRef);

    /** 凭这个凭据完成注册认证的企业，按先后。 */
    List<InviteRegistration> listRegistrations(String inviteRef);

    /**
     * 处理货袋子推来的“注册完成”回调：验证来源，返回是哪个凭据、哪家企业。重复送达返回同样的结果。
     * 验证不过报 {@link PortErrorCode#CALLBACK_VERIFICATION_FAILED}。回调的 HTTP 入口由渠道带动模块的任务写。
     */
    InviteRegistration handleRegistrationNotification(InboundNotification notification);
}
