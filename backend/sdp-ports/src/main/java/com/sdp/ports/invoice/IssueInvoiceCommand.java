package com.sdp.ports.invoice;

import com.sdp.ports.support.PortArgs;
import java.math.BigDecimal;

/**
 * 开具一张发票。字段取自原型“申请发票”弹窗和运营后台“发票处理”页签。
 *
 * @param idempotencyKey    幂等键
 * @param requestNo         本板块的开票申请编号
 * @param orderNo           订单号
 * @param buyerEnterpriseId 购买主体里申请开票的企业
 * @param type              发票类型
 * @param title             发票抬头，须与购买主体的认证主体一致（由交易模块检查）
 * @param taxpayerId        纳税人识别号
 * @param amount            开票金额，元，最多两位小数，大于零；按订单实付金额（由交易模块检查）
 * @param recipientEmail    收票邮箱
 */
public record IssueInvoiceCommand(String idempotencyKey, String requestNo, String orderNo, long buyerEnterpriseId,
                                  InvoiceType type, String title, String taxpayerId, BigDecimal amount,
                                  String recipientEmail) {

    public IssueInvoiceCommand {
        idempotencyKey = PortArgs.requireIdempotencyKey(idempotencyKey);
        requestNo = PortArgs.requireText(requestNo, "requestNo");
        orderNo = PortArgs.requireText(orderNo, "orderNo");
        PortArgs.requirePositiveId(buyerEnterpriseId, "buyerEnterpriseId");
        PortArgs.requireNonNull(type, "type");
        title = PortArgs.requireText(title, "title");
        taxpayerId = PortArgs.requireText(taxpayerId, "taxpayerId");
        amount = PortArgs.requirePositiveAmount(amount, "amount");
        recipientEmail = PortArgs.requireEmail(recipientEmail, "recipientEmail");
    }

    /** 抬头、税号、金额、邮箱不进日志。 */
    @Override
    public String toString() {
        return "IssueInvoiceCommand[requestNo=" + requestNo + ", orderNo=" + orderNo + ", type=" + type + "]";
    }
}
