package com.sdp.ports.certification.stub;

import com.sdp.ports.certification.CertificationStatus;
import com.sdp.ports.certification.EnterpriseCertification;
import com.sdp.ports.certification.EnterpriseCertificationPort;
import com.sdp.ports.support.LocalStub;
import com.sdp.ports.support.PortArgs;
import com.sdp.ports.support.StubFaults;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 企业认证端口的本地替身：一张放在内存里的企业表。
 *
 * <p>表里有哪些企业，由配置（{@code sdp.ports.enterprise-certification.stub.enterprises}）或测试代码
 * （{@link #register}）给出。表里没有的企业一律按“货袋子没有这家企业”处理，不会自动当成已认证。
 */
public class StubEnterpriseCertificationPort implements EnterpriseCertificationPort, LocalStub {

    private final Clock clock;
    private final StubFaults faults = new StubFaults();
    private final Map<Long, EnterpriseCertification> byId = new LinkedHashMap<>();

    public StubEnterpriseCertificationPort(Clock clock) {
        this.clock = clock;
    }

    @Override
    public synchronized Optional<EnterpriseCertification> findByEnterpriseId(long enterpriseId) {
        faults.check();
        PortArgs.requirePositiveId(enterpriseId, "enterpriseId");
        return Optional.ofNullable(byId.get(enterpriseId));
    }

    @Override
    public synchronized Optional<EnterpriseCertification> findByCreditCode(String unifiedSocialCreditCode) {
        faults.check();
        String code = PortArgs.requireCreditCode(unifiedSocialCreditCode, "unifiedSocialCreditCode");
        return byId.values().stream().filter(e -> e.unifiedSocialCreditCode().equals(code)).findFirst();
    }

    @Override
    public StubFaults faults() {
        return faults;
    }

    /** 放进一家企业。同一个企业标识再放一次就是覆盖；信用代码不能和别的企业重复。 */
    public synchronized EnterpriseCertification register(long enterpriseId, String enterpriseName,
                                                         String unifiedSocialCreditCode, CertificationStatus status) {
        Instant certifiedAt = status == CertificationStatus.CERTIFIED ? clock.instant() : null;
        EnterpriseCertification record = new EnterpriseCertification(enterpriseId, enterpriseName,
                unifiedSocialCreditCode, status, certifiedAt);
        boolean duplicated = byId.values().stream().anyMatch(e -> e.enterpriseId() != enterpriseId
                && e.unifiedSocialCreditCode().equals(record.unifiedSocialCreditCode()));
        if (duplicated) {
            throw new IllegalArgumentException("统一社会信用代码已被另一家企业占用");
        }
        byId.put(enterpriseId, record);
        return record;
    }

    /** 改一家企业的认证状态，例如模拟认证被撤销。 */
    public synchronized EnterpriseCertification setStatus(long enterpriseId, CertificationStatus status) {
        EnterpriseCertification current = byId.get(enterpriseId);
        if (current == null) {
            throw new IllegalArgumentException("替身里没有这家企业：" + enterpriseId);
        }
        Instant certifiedAt = status == CertificationStatus.CERTIFIED
                ? (current.certifiedAt() != null ? current.certifiedAt() : clock.instant())
                : current.certifiedAt();
        EnterpriseCertification updated = new EnterpriseCertification(enterpriseId, current.enterpriseName(),
                current.unifiedSocialCreditCode(), status, certifiedAt);
        byId.put(enterpriseId, updated);
        return updated;
    }

    public synchronized void remove(long enterpriseId) {
        byId.remove(enterpriseId);
    }

    public synchronized void clear() {
        byId.clear();
        faults.clear();
    }
}
