package com.sdp.ports.invoice;

import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.InboundNotification;

/**
 * 发票端口：复用货袋子的开票能力（INT-06、BL-03、UP-63、US-U16、US-O19）。
 *
 * <p>“开票申请”的受理流程（SM-16：待处理、已退回补充、已开具、已退回）由交易模块维护；财务点“开具”时
 * 调这个端口真的开票，结果回写到开票申请上。SM-16 写明“实际状态以货袋子为准”。
 *
 * <p>发票的状态和允许的转换：
 * <pre>
 * 开具中 ISSUING ──开具成功──▶ 已开具 ISSUED ──作废──▶ 已作废 VOIDED（终态）
 *                ──开票被拒──▶ 开票被拒 REJECTED（终态）
 * </pre>
 * 其余转换都不允许：开具中、被拒的不能作废；已作废的不能再作废；被拒、已作废的不能再变成已开具。
 *
 * <p>规则：
 * <ul>
 *   <li>开具、作废是幂等的，用幂等键。</li>
 *   <li>同一笔开票申请已经有开具中或已开具的发票，再开（换了幂等键）报
 *       {@link PortErrorCode#INVOICE_ALREADY_ISSUED}。被拒之后更正了可以重开；作废之后可以重开。</li>
 *   <li>只有已开具的发票能下载，否则报 {@link PortErrorCode#INVOICE_NOT_ISSUED}。</li>
 *   <li>开票金额按订单实付金额、抬头与购买主体的认证主体一致，这两条由交易模块在调用前检查；端口只校验金额格式。</li>
 * </ul>
 */
public interface InvoicePort {

    /** 开具一张发票。幂等。返回时可能已经开具，也可能还在开具中（结果随后由回调或查询得到）。 */
    Invoice issue(IssueInvoiceCommand command);

    /**
     * 查发票的最新状态。
     *
     * @throws com.sdp.common.error.BizException 不存在报 {@link PortErrorCode#INVOICE_NOT_FOUND}
     */
    Invoice query(String invoiceId);

    /**
     * 作废已开具的发票（作废重开时用）。幂等。状态不是已开具的报
     * {@link PortErrorCode#INVOICE_STATE_NOT_ALLOWED}。
     */
    Invoice voidInvoice(VoidInvoiceCommand command);

    /** 下载已开具的发票文件。 */
    InvoiceDocument download(String invoiceId, InvoiceFileFormat format);

    /**
     * 处理货袋子推来的开票结果回调：验证来源，返回发票的最新状态。重复送达返回同样的结果。
     * 验证不过报 {@link PortErrorCode#CALLBACK_VERIFICATION_FAILED}。回调的 HTTP 入口由交易模块的任务写。
     */
    Invoice handleInvoiceNotification(InboundNotification notification);
}
