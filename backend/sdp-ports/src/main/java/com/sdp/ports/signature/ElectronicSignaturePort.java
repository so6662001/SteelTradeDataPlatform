package com.sdp.ports.signature;

import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.InboundNotification;

/**
 * 电子签约端口：协议和合同的在线签署（INT-10、BL-01、SQ-09“生成电子合同、签署完成”、US-D01《数据授权协议》）。
 *
 * <p><b>兜底</b>（PRD 09 第 3 节）：货袋子没有电子签章能力时，{@link #availability()} 返回
 * {@link PortAvailability#NOT_PROVIDED}，其余方法一律报 {@link PortErrorCode#CAPABILITY_NOT_PROVIDED}。
 * 这时一期用“在线勾选确认 + 记录协议版本、确认人、时间”代替，合同线下盖章：由业务模块自己把这三项写进
 * 协议签署记录（AGREEMENT_SIGNING），不调用这个端口。
 * 有电子签约时，签署完成的 {@link SigningTask} 同样带着协议版本、签署人、签署时间，业务模块用同一张表记录。
 *
 * <p>签署任务的状态和允许的转换：
 * <pre>
 * 待签署 PENDING ──签署人签署──▶ 已签署 SIGNED（终态）
 *                ──签署人拒签──▶ 已拒签 REJECTED（终态）
 *                ──到截止时间──▶ 已过期 EXPIRED（终态）
 *                ──发起方撤销──▶ 已撤销 CANCELLED（终态）
 * </pre>
 * 其余转换都不允许：已签署的不能撤销、不能再签；拒签、过期、撤销的不能再变成已签署，要重新发起。
 *
 * <p>规则：
 * <ul>
 *   <li>发起签署是幂等的，用幂等键。</li>
 *   <li>谁来签由业务模块决定并传入（《数据授权协议》须企业管理员签）。平台和厂家不能代签，端口也不提供代签的方法。</li>
 *   <li>只有已签署的任务能下载签署后的文件，否则报 {@link PortErrorCode#SIGNING_NOT_SIGNED}。</li>
 * </ul>
 */
public interface ElectronicSignaturePort {

    /** 货袋子有没有提供电子签约能力。业务代码先看这个值。 */
    PortAvailability availability();

    /** 发起一次签署，得到待签署的任务和签署页地址。幂等。 */
    SigningTask createSigningTask(CreateSigningTaskCommand command);

    /**
     * 查签署任务的最新状态。到了截止时间还没签的，查到的是已过期。
     *
     * @throws com.sdp.common.error.BizException 不存在报 {@link PortErrorCode#SIGNING_NOT_FOUND}
     */
    SigningTask query(String signingId);

    /**
     * 撤销待签署的任务。已撤销的再撤销原样返回；已签署的报 {@link PortErrorCode#SIGNING_ALREADY_SIGNED}；
     * 已拒签、已过期的报 {@link PortErrorCode#SIGNING_STATE_NOT_ALLOWED}。
     */
    SigningTask cancel(String signingId);

    /** 下载签署后的文件（合同下载，UP-60）。 */
    SignedDocument downloadSignedDocument(String signingId);

    /**
     * 处理货袋子推来的签署结果回调：验证来源，返回签署任务的最新状态。重复送达返回同样的结果。
     * 验证不过报 {@link PortErrorCode#CALLBACK_VERIFICATION_FAILED}。回调的 HTTP 入口由用到它的业务任务写。
     */
    SigningTask handleSigningNotification(InboundNotification notification);
}
