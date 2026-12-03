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
 * @param businessScope           营业执照上的经营范围，只读，运营审核厂家资格时对照用（US-O03）；
 *                                货袋子没有给的为 null。真实来源在接货袋子企业认证时定（T-M9-04）
 */
public record EnterpriseCertification(long enterpriseId, String enterpriseName, String unifiedSocialCreditCode,
                                      CertificationStatus status, Instant certifiedAt, String businessScope) {

    /** 经营范围最长多少字。工商登记的经营范围常有几百字，比别的文字放得宽。 */
    public static final int MAX_BUSINESS_SCOPE_LENGTH = 2000;

    /** 不带经营范围的认证结果。 */
    public EnterpriseCertification(long enterpriseId, String enterpriseName, String unifiedSocialCreditCode,
                                   CertificationStatus status, Instant certifiedAt) {
        this(enterpriseId, enterpriseName, unifiedSocialCreditCode, status, certifiedAt, null);
    }

    public EnterpriseCertification {
        PortArgs.requirePositiveId(enterpriseId, "enterpriseId");
        enterpriseName = PortArgs.requireText(enterpriseName, "enterpriseName");
        unifiedSocialCreditCode = PortArgs.requireCreditCode(unifiedSocialCreditCode, "unifiedSocialCreditCode");
        PortArgs.requireNonNull(status, "status");
        if (status == CertificationStatus.CERTIFIED) {
            PortArgs.requireNonNull(certifiedAt, "certifiedAt");
        }
        businessScope = PortArgs.optionalText(businessScope, MAX_BUSINESS_SCOPE_LENGTH, "businessScope");
    }

    public boolean isCertified() {
        return status == CertificationStatus.CERTIFIED;
    }

    /** 企业名称、信用代码和经营范围不进日志。 */
    @Override
    public String toString() {
        return "EnterpriseCertification[enterpriseId=" + enterpriseId + ", status=" + status + "]";
    }
}
