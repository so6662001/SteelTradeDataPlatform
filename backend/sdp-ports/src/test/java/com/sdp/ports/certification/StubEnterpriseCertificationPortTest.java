package com.sdp.ports.certification;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.certification.stub.StubEnterpriseCertificationPort;
import com.sdp.ports.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 本地替身通过企业认证端口的契约测试；另外测替身自己的行为（登记、改状态、故障注入）。
 */
class StubEnterpriseCertificationPortTest extends EnterpriseCertificationPortContract {

    private final MutableClock clock = MutableClock.atFixedStart();
    private final StubEnterpriseCertificationPort stub = new StubEnterpriseCertificationPort(clock);

    @BeforeEach
    void 登记四家企业() {
        stub.register(CERTIFIED_ID, CERTIFIED_NAME, CERTIFIED_CODE, CertificationStatus.CERTIFIED, CERTIFIED_SCOPE);
        stub.register(IN_REVIEW_ID, "审核中的企业", IN_REVIEW_CODE, CertificationStatus.IN_REVIEW);
        stub.register(NOT_SUBMITTED_ID, "未提交认证的企业", NOT_SUBMITTED_CODE, CertificationStatus.NOT_SUBMITTED);
        stub.register(INVALIDATED_ID, "认证已失效的企业", INVALIDATED_CODE, CertificationStatus.INVALIDATED);
    }

    @Override
    protected EnterpriseCertificationPort port() {
        return stub;
    }

    @Test
    void 没有登记的企业一律查不到_替身不会凭空造出已认证的企业() {
        StubEnterpriseCertificationPort empty = new StubEnterpriseCertificationPort(clock);

        assertThat(empty.findByEnterpriseId(1L)).isEmpty();
        assertThat(empty.findByEnterpriseId(CERTIFIED_ID)).isEmpty();
        assertFailsWith(PortErrorCode.ENTERPRISE_NOT_CERTIFIED, () -> empty.requireCertified(CERTIFIED_ID));
    }

    @Test
    void 认证通过的时间取登记时的时钟() {
        Instant registeredAt = clock.instant();
        clock.advance(Duration.ofDays(3));

        assertThat(stub.findByEnterpriseId(CERTIFIED_ID).orElseThrow().certifiedAt()).isEqualTo(registeredAt);
    }

    @Test
    void 可以模拟认证被撤销_之后不再算已认证() {
        stub.setStatus(CERTIFIED_ID, CertificationStatus.INVALIDATED);

        assertThat(stub.findByEnterpriseId(CERTIFIED_ID).orElseThrow().status())
                .isEqualTo(CertificationStatus.INVALIDATED);
        assertFailsWith(PortErrorCode.ENTERPRISE_NOT_CERTIFIED, () -> stub.requireCertified(CERTIFIED_ID));
    }

    @Test
    void 可以模拟审核通过() {
        stub.setStatus(IN_REVIEW_ID, CertificationStatus.CERTIFIED);

        assertThat(stub.requireCertified(IN_REVIEW_ID).certifiedAt()).isNotNull();
    }

    @Test
    void 同一个企业标识再登记就是覆盖_信用代码不能和别的企业重复() {
        stub.register(CERTIFIED_ID, "改了名的钢厂", CERTIFIED_CODE, CertificationStatus.CERTIFIED);

        assertThat(stub.findByEnterpriseId(CERTIFIED_ID).orElseThrow().enterpriseName()).isEqualTo("改了名的钢厂");
        assertThatThrownBy(() -> stub.register(2000L, "另一家", CERTIFIED_CODE, CertificationStatus.CERTIFIED))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 登记时没有另给经营范围的_替身给带替身数据字样的示例文字() {
        EnterpriseCertification found = stub.findByEnterpriseId(IN_REVIEW_ID).orElseThrow();

        assertThat(found.businessScope()).isEqualTo(StubEnterpriseCertificationPort.STUB_BUSINESS_SCOPE)
                .contains("替身数据");
    }

    @Test
    void 可以模拟货袋子没有给经营范围_空白的当作没有() {
        stub.register(2001L, "没有经营范围的企业", "91310000MA1K4EEE0E", CertificationStatus.CERTIFIED, null);
        stub.register(2002L, "经营范围是空白的企业", "91310000MA1K4FFF0F", CertificationStatus.CERTIFIED, "   ");

        assertThat(stub.findByEnterpriseId(2001L).orElseThrow().businessScope()).isNull();
        assertThat(stub.findByEnterpriseId(2002L).orElseThrow().businessScope()).isNull();
        assertThat(stub.requireCertified(2001L).isCertified()).isTrue();
    }

    @Test
    void 改认证状态不动经营范围_经营范围可以单独改() {
        stub.setStatus(CERTIFIED_ID, CertificationStatus.INVALIDATED);
        assertThat(stub.findByEnterpriseId(CERTIFIED_ID).orElseThrow().businessScope()).isEqualTo(CERTIFIED_SCOPE);

        stub.setBusinessScope(CERTIFIED_ID, " 金属材料销售；钢材加工配送 ");
        EnterpriseCertification changed = stub.findByEnterpriseId(CERTIFIED_ID).orElseThrow();
        assertThat(changed.businessScope()).isEqualTo("金属材料销售；钢材加工配送");
        assertThat(changed.status()).isEqualTo(CertificationStatus.INVALIDATED);
        assertThat(changed.enterpriseName()).isEqualTo(CERTIFIED_NAME);

        stub.setBusinessScope(CERTIFIED_ID, null);
        assertThat(stub.findByEnterpriseId(CERTIFIED_ID).orElseThrow().businessScope()).isNull();
        assertThatThrownBy(() -> stub.setBusinessScope(UNKNOWN_ID, "没有这家")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 经营范围最长两千字_超过的不收_不带经营范围的写法照旧可用() {
        String longest = "制".repeat(EnterpriseCertification.MAX_BUSINESS_SCOPE_LENGTH);
        assertThat(new EnterpriseCertification(3001L, "经营范围很长的企业", "91310000MA1K4GGG0G",
                CertificationStatus.IN_REVIEW, null, longest).businessScope()).hasSize(2000);
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> new EnterpriseCertification(3001L,
                "经营范围很长的企业", "91310000MA1K4GGG0G", CertificationStatus.IN_REVIEW, null, longest + "造"));

        assertThat(new EnterpriseCertification(3002L, "没有带经营范围的企业", "91310000MA1K4HHH0H",
                CertificationStatus.IN_REVIEW, null).businessScope()).isNull();
    }

    @Test
    void 移除和清空之后查不到() {
        stub.remove(CERTIFIED_ID);
        assertThat(stub.findByEnterpriseId(CERTIFIED_ID)).isEmpty();
        assertThat(stub.findByCreditCode(CERTIFIED_CODE)).isEmpty();

        stub.clear();
        assertThat(stub.findByEnterpriseId(IN_REVIEW_ID)).isEmpty();
    }

    @Test
    void 故障注入让下一次查询报外部服务不可用_再查恢复正常() {
        stub.faults().unavailableOnce();

        assertFailsWith(PortErrorCode.UPSTREAM_UNAVAILABLE, () -> stub.findByEnterpriseId(CERTIFIED_ID));
        assertThat(stub.findByEnterpriseId(CERTIFIED_ID)).isPresent();
    }

    @Test
    void 认证服务不可用时要求已认证的检查报外部服务不可用_不会当成未认证() {
        stub.faults().timeoutOnce();

        assertFailsWith(PortErrorCode.UPSTREAM_TIMEOUT, () -> stub.requireCertified(CERTIFIED_ID));
    }
}
