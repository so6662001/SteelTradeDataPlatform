package com.sdp.ports.banktransfer;

import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import java.util.Optional;

/**
 * 对公核销端口：对公转账的到账匹配与核销（INT-05、BL-02、US-U10、US-O18、OP-07，页面 PG-O13“对公核销”页签）。
 *
 * <p>流程：厂家上传转账凭证 → 登记一笔待核销的对公转账 → 按“金额 + 付款户名”匹配银行到账流水 →
 * 平台财务核对后确认核销 → 交易模块把订单改成“已支付（待生效）”。金额或户名不一致的不能直接核销，
 * 只能退回购买主体补充凭证或补足差额。
 *
 * <p><b>兜底</b>（PRD 09 第 3 节）：货袋子没有对公转账核销能力时，{@link #availability()} 返回
 * {@link PortAvailability#NOT_PROVIDED}，其余方法一律报 {@link PortErrorCode#CAPABILITY_NOT_PROVIDED}。
 * 这时由本板块自建的核销页处理：财务线下核对银行流水，在本板块里记录核销结果，不调用这个端口。
 *
 * <p>对公转账记录的状态和允许的转换：
 * <pre>
 * 待核销 PENDING ──确认核销（须已匹配）──▶ 已核销 VERIFIED（终态）
 *                ──退回补充──▶ 已退回补充 RETURNED ──补充后重新提交──▶ 待核销
 * 待核销、已退回补充 ──取消──▶ 已取消 CANCELLED（终态）
 * </pre>
 * 其余转换都不允许。对已核销的记录做任何写操作，报 {@link PortErrorCode#TRANSFER_ALREADY_VERIFIED}
 * （已核销的不能重复核销）；其他不允许的转换报 {@link PortErrorCode#TRANSFER_STATE_NOT_ALLOWED}。
 *
 * <p>规则：
 * <ul>
 *   <li>登记、确认核销、退回、重新提交都是幂等的，用幂等键。</li>
 *   <li>确认核销的前提是到账流水已匹配（金额与付款户名都一致）。未匹配到流水报
 *       {@link PortErrorCode#TRANSFER_RECEIPT_NOT_FOUND}，金额不一致报
 *       {@link PortErrorCode#TRANSFER_AMOUNT_MISMATCH}，户名不一致报 {@link PortErrorCode#TRANSFER_PAYER_MISMATCH}。</li>
 *   <li>一笔到账流水只能核销一笔对公转账。</li>
 *   <li>一笔订单同时只能有一笔处理中的对公转账：已核销的再登记报
 *       {@link PortErrorCode#TRANSFER_ALREADY_VERIFIED}，待核销或已退回补充的再登记（换了幂等键）报
 *       {@link PortErrorCode#TRANSFER_CLAIM_EXISTS}。</li>
 * </ul>
 */
public interface BankTransferReconciliationPort {

    /** 货袋子有没有提供对公转账核销能力。业务代码先看这个值。 */
    PortAvailability availability();

    /** 登记一笔待核销的对公转账（厂家上传凭证之后）。幂等。 */
    TransferClaim submitClaim(SubmitTransferClaimCommand command);

    /**
     * 查一笔对公转账的最新情况，含到账流水的匹配结果。待核销列表的“到账流水匹配情况”一列取自这里。
     *
     * @throws com.sdp.common.error.BizException 不存在报 {@link PortErrorCode#TRANSFER_CLAIM_NOT_FOUND}
     */
    TransferClaim queryClaim(String claimId);

    /** 一笔订单当前处理中或已核销的对公转账；没有时为空。已取消的不算。 */
    Optional<TransferClaim> findCurrentClaimOfOrder(String orderNo);

    /** 财务确认核销。幂等。 */
    TransferClaim confirm(ConfirmTransferCommand command);

    /** 财务退回购买主体补充凭证或补足差额。幂等。 */
    TransferClaim returnForSupplement(ReturnTransferCommand command);

    /** 购买主体补充后重新提交，或财务撤销退回：回到待核销，重新匹配到账流水。幂等。 */
    TransferClaim resubmit(ResubmitTransferCommand command);

    /** 取消（订单取消时用）。已取消的再取消原样返回。 */
    TransferClaim cancel(String claimId);
}
