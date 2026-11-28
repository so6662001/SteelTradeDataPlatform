package com.sdp.ports.certification;

import com.sdp.common.error.BizException;
import com.sdp.ports.PortErrorCode;
import java.util.Optional;

/**
 * 企业认证端口：读货袋子的企业认证结果（INT-02）。
 *
 * <p>本板块复用货袋子的企业认证，不重复认证（US-D01、DN-01）；企业名称、统一社会信用代码取自货袋子
 * （PRD 05 第 9 节）。这个端口只读，认证本身在货袋子办理。
 *
 * <p>端口不提供的内容：企业是上游还是下游、资格品类、集团关联关系。这些由本板块自己登记和审核
 * （INT-02“本板块另需识别上游和下游身份”），货袋子有没有对应字段还不知道（Q-06）。
 * 也不取法定代表人、联系人、电话等本板块用不到的认证信息。
 */
public interface EnterpriseCertificationPort {

    /**
     * 按企业标识查认证结果。
     *
     * @return 货袋子没有这家企业时为空
     */
    Optional<EnterpriseCertification> findByEnterpriseId(long enterpriseId);

    /**
     * 按统一社会信用代码查。邀请流程用它判断名单上的企业是否已经在平台（FL-10）。
     *
     * <p>查到与否都不能回显给邀请方：导入和发送邀请时不提示对方是否已在平台（UP-82、PV-72）。
     *
     * @return 货袋子没有这家企业时为空
     */
    Optional<EnterpriseCertification> findByCreditCode(String unifiedSocialCreditCode);

    /**
     * 要求企业已通过认证，否则报 {@link PortErrorCode#ENTERPRISE_NOT_CERTIFIED}。
     * 企业不存在、未提交、审核中、认证已失效，都算没有通过。
     */
    default EnterpriseCertification requireCertified(long enterpriseId) {
        return findByEnterpriseId(enterpriseId)
                .filter(EnterpriseCertification::isCertified)
                .orElseThrow(() -> new BizException(PortErrorCode.ENTERPRISE_NOT_CERTIFIED));
    }
}
