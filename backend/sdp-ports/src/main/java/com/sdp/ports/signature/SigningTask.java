package com.sdp.ports.signature;

import java.net.URI;
import java.time.Instant;

/**
 * 一个签署任务的当前情况。
 *
 * <p>签署完成后，{@code documentVersion}、{@code signerUserId}、{@code signedAt} 就是协议签署记录要记的
 * 协议版本、签署人、签署时间（PRD 05 的 AGREEMENT_SIGNING）。
 *
 * @param signingId          端口返回的签署任务标识
 * @param businessRef        本板块的业务编号
 * @param documentType       文件的种类
 * @param documentVersion    协议版本或合同模板版本
 * @param documentDigest     所签文件内容的 SHA-256 摘要
 * @param signerEnterpriseId 签署企业
 * @param signerUserId       签署人
 * @param status             状态
 * @param signUrl            签署页地址，待签署时让签署人去这里签
 * @param expireAt           签署截止时间
 * @param createdAt          发起时间
 * @param signedAt           签署时间；没有签署为 null
 */
public record SigningTask(String signingId, String businessRef, String documentType, String documentVersion,
                          String documentDigest, long signerEnterpriseId, long signerUserId, SigningStatus status,
                          URI signUrl, Instant expireAt, Instant createdAt, Instant signedAt) {

    public boolean isSigned() {
        return status == SigningStatus.SIGNED;
    }
}
