package com.sdp.ports.certification;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.ports.PortErrorCode;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * 企业认证端口的契约测试。本地替身要通过；以后真的货袋子适配实现也要通过同一套。
 *
 * <p>子类提供端口，并保证货袋子一侧有下面四家企业（各一种认证状态），没有 {@link #UNKNOWN_ID} 这家企业。
 */
public abstract class EnterpriseCertificationPortContract {

    protected static final long CERTIFIED_ID = 1001L;
    protected static final String CERTIFIED_NAME = "华东某钢厂有限公司";
    protected static final String CERTIFIED_CODE = "91310000MA1K4AAA0A";
    /** 已认证的那家企业营业执照上的经营范围。 */
    protected static final String CERTIFIED_SCOPE = "钢铁冶炼、钢压延加工；金属制品制造";
    protected static final long IN_REVIEW_ID = 1002L;
    protected static final String IN_REVIEW_CODE = "91310000MA1K4BBB0B";
    protected static final long NOT_SUBMITTED_ID = 1003L;
    protected static final String NOT_SUBMITTED_CODE = "91310000MA1K4CCC0C";
    protected static final long INVALIDATED_ID = 1004L;
    protected static final String INVALIDATED_CODE = "91310000MA1K4DDD0D";
    protected static final long UNKNOWN_ID = 9999L;
    protected static final String UNKNOWN_CODE = "91310000MA1K4ZZZ0Z";

    protected abstract EnterpriseCertificationPort port();

    @Test
    void 按企业标识查到已认证的企业_带名称和统一社会信用代码() {
        EnterpriseCertification found = port().findByEnterpriseId(CERTIFIED_ID).orElseThrow();

        assertThat(found.enterpriseId()).isEqualTo(CERTIFIED_ID);
        assertThat(found.enterpriseName()).isEqualTo(CERTIFIED_NAME);
        assertThat(found.unifiedSocialCreditCode()).isEqualTo(CERTIFIED_CODE);
        assertThat(found.status()).isEqualTo(CertificationStatus.CERTIFIED);
        assertThat(found.isCertified()).isTrue();
        assertThat(found.certifiedAt()).isNotNull();
    }

    @Test
    void 按统一社会信用代码查到同一家企业() {
        Optional<EnterpriseCertification> found = port().findByCreditCode(CERTIFIED_CODE);

        assertThat(found).map(EnterpriseCertification::enterpriseId).contains(CERTIFIED_ID);
    }

    @Test
    void 货袋子没有的企业查到空_不报错() {
        assertThat(port().findByEnterpriseId(UNKNOWN_ID)).isEmpty();
        assertThat(port().findByCreditCode(UNKNOWN_CODE)).isEmpty();
    }

    @Test
    void 审核中_未提交_已失效的企业能查到但不算已认证() {
        assertThat(port().findByEnterpriseId(IN_REVIEW_ID).orElseThrow().status())
                .isEqualTo(CertificationStatus.IN_REVIEW);
        assertThat(port().findByEnterpriseId(NOT_SUBMITTED_ID).orElseThrow().status())
                .isEqualTo(CertificationStatus.NOT_SUBMITTED);
        assertThat(port().findByEnterpriseId(INVALIDATED_ID).orElseThrow().status())
                .isEqualTo(CertificationStatus.INVALIDATED);
        assertThat(port().findByEnterpriseId(IN_REVIEW_ID).orElseThrow().isCertified()).isFalse();
        assertThat(port().findByEnterpriseId(NOT_SUBMITTED_ID).orElseThrow().isCertified()).isFalse();
        assertThat(port().findByEnterpriseId(INVALIDATED_ID).orElseThrow().isCertified()).isFalse();
    }

    @Test
    void 要求已认证时_已认证的企业通过() {
        assertThat(port().requireCertified(CERTIFIED_ID).enterpriseId()).isEqualTo(CERTIFIED_ID);
    }

    @Test
    void 要求已认证时_不存在_审核中_未提交_已失效的企业都报企业未通过认证() {
        assertFailsWith(PortErrorCode.ENTERPRISE_NOT_CERTIFIED, () -> port().requireCertified(UNKNOWN_ID));
        assertFailsWith(PortErrorCode.ENTERPRISE_NOT_CERTIFIED, () -> port().requireCertified(IN_REVIEW_ID));
        assertFailsWith(PortErrorCode.ENTERPRISE_NOT_CERTIFIED, () -> port().requireCertified(NOT_SUBMITTED_ID));
        assertFailsWith(PortErrorCode.ENTERPRISE_NOT_CERTIFIED, () -> port().requireCertified(INVALIDATED_ID));
    }

    @Test
    void 不合格的查询参数被拒绝() {
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> port().findByEnterpriseId(0L));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> port().findByEnterpriseId(-1L));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> port().findByCreditCode("123"));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT,
                () -> port().findByCreditCode("91310000ma1k4aaa0a"));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> port().findByCreditCode(null));
    }

    @Test
    void 认证结果的文字描述里不带企业名称和统一社会信用代码() {
        EnterpriseCertification found = port().findByEnterpriseId(CERTIFIED_ID).orElseThrow();

        assertThat(found.toString()).doesNotContain(CERTIFIED_NAME).doesNotContain(CERTIFIED_CODE);
    }

    @Test
    void 营业执照经营范围原样带出_按标识和按信用代码查到的一样_不进文字描述() {
        EnterpriseCertification found = port().findByEnterpriseId(CERTIFIED_ID).orElseThrow();

        assertThat(found.businessScope()).isEqualTo(CERTIFIED_SCOPE);
        assertThat(port().findByCreditCode(CERTIFIED_CODE).orElseThrow().businessScope()).isEqualTo(CERTIFIED_SCOPE);
        assertThat(port().requireCertified(CERTIFIED_ID).businessScope()).isEqualTo(CERTIFIED_SCOPE);
        assertThat(found.toString()).doesNotContain(CERTIFIED_SCOPE).doesNotContain("钢压延");
    }
}
