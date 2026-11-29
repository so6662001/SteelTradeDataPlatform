package com.sdp.enterprise;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.auth.AuthErrorCode;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCategory;
import com.sdp.common.error.ErrorCode;
import com.sdp.ports.PortErrorCode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class EnterpriseErrorCodeTest {

    @Test
    void 编号不重复() {
        Set<Integer> seen = new HashSet<>();
        for (EnterpriseErrorCode code : EnterpriseErrorCode.values()) {
            assertThat(seen.add(code.code())).as(code.name() + " 的编号重复了").isTrue();
        }
    }

    @Test
    void 编号都在x6xx子段的60到99() {
        for (EnterpriseErrorCode code : EnterpriseErrorCode.values()) {
            assertThat(code.code() % 1000).as(code.name()).isBetween(660, 699);
            assertThat(code.category()).as(code.name()).isIn(ErrorCategory.BUSINESS_STATE, ErrorCategory.INTERNAL);
        }
    }

    @Test
    void 不和别的模块已经登记的错误码撞号() {
        List<ErrorCode> others = new ArrayList<>();
        others.addAll(Arrays.asList(CommonErrorCode.values()));
        others.addAll(Arrays.asList(PortErrorCode.values()));
        others.addAll(Arrays.asList(AuthErrorCode.values()));
        others.addAll(Arrays.asList(AuditErrorCode.values()));
        Set<Integer> taken = new HashSet<>();
        others.forEach(code -> taken.add(code.code()));

        for (EnterpriseErrorCode code : EnterpriseErrorCode.values()) {
            assertThat(taken).as(code.name()).doesNotContain(code.code());
        }
    }

    @Test
    void HTTP状态与分段相称_平台内部是5xx_其余是4xx() {
        for (EnterpriseErrorCode code : EnterpriseErrorCode.values()) {
            if (code.category() == ErrorCategory.INTERNAL) {
                assertThat(code.httpStatus()).as(code.name()).isBetween(500, 599);
            } else {
                assertThat(code.httpStatus()).as(code.name()).isBetween(400, 499);
            }
        }
        assertThat(EnterpriseErrorCode.ENTERPRISE_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED.httpStatus()).isEqualTo(409);
        assertThat(EnterpriseErrorCode.SECTOR_STATUS_CONFLICT.httpStatus()).isEqualTo(409);
    }

    @Test
    void 对外的提示不为空_不带数字_不带内部细节() {
        for (EnterpriseErrorCode code : EnterpriseErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank().doesNotContainPattern("[0-9]")
                    .doesNotContain("货袋子").doesNotContain("替身").doesNotContain("Exception")
                    .doesNotContain("表").doesNotContain("SQL");
        }
    }

    @Test
    void 状态机用到的几个编号固定不变() {
        assertThat(EnterpriseErrorCode.ENTERPRISE_NOT_FOUND.code()).isEqualTo(3660);
        assertThat(EnterpriseErrorCode.NOT_DOWNSTREAM_ENTERPRISE.code()).isEqualTo(3661);
        assertThat(EnterpriseErrorCode.SECTOR_TRANSITION_NOT_ALLOWED.code()).isEqualTo(3662);
        assertThat(EnterpriseErrorCode.SECTOR_STATUS_CONFLICT.code()).isEqualTo(3663);
        assertThat(EnterpriseErrorCode.PAUSE_IMPACT_NOT_ACKNOWLEDGED.code()).isEqualTo(3664);
        assertThat(EnterpriseErrorCode.OPERATOR_REASON_REQUIRED.code()).isEqualTo(3665);
        assertThat(EnterpriseErrorCode.RESUME_BY_OTHER_PARTY.code()).isEqualTo(3666);
        assertThat(EnterpriseErrorCode.COOLING_OFF_NOT_ENDED.code()).isEqualTo(3667);
        assertThat(EnterpriseErrorCode.COOLING_OFF_ENDED.code()).isEqualTo(3668);
        assertThat(EnterpriseErrorCode.CERTIFICATION_NOT_CONNECTED.code()).isEqualTo(5660);
    }
}
