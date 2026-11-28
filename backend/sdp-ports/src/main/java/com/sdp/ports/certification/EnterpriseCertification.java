package com.sdp.ports.certification;

import com.sdp.ports.support.PortArgs;
import java.time.Instant;

/**
 * 一家企业在货袋子的认证结果。
 *
 * @param enterpriseId            企业标识（货袋子的企业标识，本板块直接引用）
 * @param enterpriseName          企业名称，取自认证主体
 * @param unifiedSocialCreditCode 统一社会信用代码，18 位
 * @param status                  认证状态
 * @param certifiedAt             认证通过的时间；没有通过过的为 null
 */
public record EnterpriseCertification(long enterpriseId, String enterpriseName, String unifiedSocialCreditCode,
                                      CertificationStatus status, Instant certifiedAt) {

    public EnterpriseCertification {
        PortArgs.requirePositiveId(enterpriseId, "enterpriseId");
        enterpriseName = PortArgs.requireText(enterpriseName, "enterpriseName");
        unifiedSocialCreditCode = PortArgs.requireCreditCode(unifiedSocialCreditCode, "unifiedSocialCreditCode");
        PortArgs.requireNonNull(status, "status");
        if (status == CertificationStatus.CERTIFIED) {
            PortArgs.requireNonNull(certifiedAt, "certifiedAt");
        }
    }

    public boolean isCertified() {
        return status == CertificationStatus.CERTIFIED;
    }

    /** 企业名称和信用代码不进日志。 */
    @Override
    public String toString() {
        return "EnterpriseCertification[enterpriseId=" + enterpriseId + ", status=" + status + "]";
    }
}
