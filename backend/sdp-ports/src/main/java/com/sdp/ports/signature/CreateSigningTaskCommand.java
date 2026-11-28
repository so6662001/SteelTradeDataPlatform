package com.sdp.ports.signature;

import com.sdp.ports.support.PortArgs;
import java.time.Instant;

/**
 * 发起一次签署。
 *
 * @param idempotencyKey     幂等键
 * @param businessRef        本板块的业务编号：订单合同用订单号，协议用协议签署记录的编号
 * @param documentType       文件的种类，本板块自己的编码，例如数据授权协议、数据服务协议、价格数据授权条款、订单合同
 * @param documentVersion    协议版本或合同模板版本。协议更新后是否要重新签署，靠它判断
 * @param document           要签的文件
 * @param signerEnterpriseId 签署企业，从登录态取
 * @param signerUserId       签署人，从登录态取
 * @param expireAt           签署截止时间
 */
public record CreateSigningTaskCommand(String idempotencyKey, String businessRef, String documentType,
                                       String documentVersion, SigningDocument document, long signerEnterpriseId,
                                       long signerUserId, Instant expireAt) {

    public CreateSigningTaskCommand {
        idempotencyKey = PortArgs.requireIdempotencyKey(idempotencyKey);
        businessRef = PortArgs.requireText(businessRef, "businessRef");
        documentType = PortArgs.requireText(documentType, "documentType");
        documentVersion = PortArgs.requireText(documentVersion, "documentVersion");
        PortArgs.requireNonNull(document, "document");
        PortArgs.requirePositiveId(signerEnterpriseId, "signerEnterpriseId");
        PortArgs.requirePositiveId(signerUserId, "signerUserId");
        PortArgs.requireNonNull(expireAt, "expireAt");
    }
}
