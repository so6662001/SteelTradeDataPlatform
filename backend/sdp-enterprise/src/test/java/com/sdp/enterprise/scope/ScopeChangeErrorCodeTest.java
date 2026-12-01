package com.sdp.enterprise.scope;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCategory;
import com.sdp.common.error.ErrorCode;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.admission.AdmissionErrorCode;
import com.sdp.enterprise.qualification.QualificationErrorCode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ScopeChangeErrorCodeTest {

    @Test
    void 编号不重复_都在x9xx子段后两位10到29里_从10起连续() {
        Set<Integer> seen = new HashSet<>();
        int next = 3910;
        for (ScopeChangeErrorCode code : ScopeChangeErrorCode.values()) {
            assertThat(seen.add(code.code())).as(code.name() + " 的编号重复了").isTrue();
            assertThat(code.code()).as(code.name()).isBetween(3910, 3929).isEqualTo(next++);
            assertThat(code.category()).as(code.name()).isEqualTo(ErrorCategory.BUSINESS_STATE);
            assertThat(code.name()).startsWith("SCOPE_CHANGE_");
        }
        assertThat(ScopeChangeErrorCode.values()).hasSize(15);
    }

    @Test
    void 不和企业模块里别的错误码撞号() {
        List<ErrorCode> others = new ArrayList<>();
        others.addAll(Arrays.asList(CommonErrorCode.values()));
        others.addAll(Arrays.asList(AuditErrorCode.values()));
        others.addAll(Arrays.asList(EnterpriseErrorCode.values()));
        others.addAll(Arrays.asList(AdmissionErrorCode.values()));
        others.addAll(Arrays.asList(QualificationErrorCode.values()));
        Set<Integer> taken = new HashSet<>();
        others.forEach(code -> taken.add(code.code()));
        for (ScopeChangeErrorCode code : ScopeChangeErrorCode.values()) {
            assertThat(taken).as(code.name()).doesNotContain(code.code());
        }
    }

    @Test
    void HTTP状态_找不到是404_状态不对是409_填得不对是400() {
        for (ScopeChangeErrorCode code : ScopeChangeErrorCode.values()) {
            assertThat(code.httpStatus()).as(code.name()).isIn(400, 404, 409);
        }
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_QUALIFICATION_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_TRANSITION_NOT_ALLOWED.httpStatus()).isEqualTo(409);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_STATUS_CONFLICT.httpStatus()).isEqualTo(409);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_REMOVES_ALL.httpStatus()).isEqualTo(409);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_ALREADY_OPEN.httpStatus()).isEqualTo(409);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_NOT_INITIATOR.httpStatus()).isEqualTo(409);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_REVIEWER_SAME.httpStatus()).isEqualTo(409);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_QUALIFICATION_NOT_EFFECTIVE.httpStatus()).isEqualTo(409);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_NOT_ACTIVE.httpStatus()).isEqualTo(400);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_IMPACT_NOT_CONFIRMED.httpStatus()).isEqualTo(400);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_REGISTERED.httpStatus()).isEqualTo(400);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_EFFECTIVE_DATE_INVALID.httpStatus()).isEqualTo(400);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_REJECT_REASON_REQUIRED.httpStatus()).isEqualTo(400);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_REASON_REQUIRED.httpStatus()).isEqualTo(400);
    }

    @Test
    void 对外的提示不为空_不带数字_不带内部细节() {
        for (ScopeChangeErrorCode code : ScopeChangeErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank().doesNotContainPattern("[0-9]")
                    .doesNotContain("货袋子").doesNotContain("替身").doesNotContain("Exception")
                    .doesNotContain("SQL");
        }
    }

    @Test
    void 编号固定不变() {
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_NOT_FOUND.code()).isEqualTo(3910);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_TRANSITION_NOT_ALLOWED.code()).isEqualTo(3911);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_STATUS_CONFLICT.code()).isEqualTo(3912);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_NOT_ACTIVE.code()).isEqualTo(3913);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_REMOVES_ALL.code()).isEqualTo(3914);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_IMPACT_NOT_CONFIRMED.code()).isEqualTo(3915);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_ALREADY_OPEN.code()).isEqualTo(3916);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_CATEGORY_REGISTERED.code()).isEqualTo(3917);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_QUALIFICATION_NOT_FOUND.code()).isEqualTo(3918);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_NOT_INITIATOR.code()).isEqualTo(3919);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_EFFECTIVE_DATE_INVALID.code()).isEqualTo(3920);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_REVIEWER_SAME.code()).isEqualTo(3921);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_REJECT_REASON_REQUIRED.code()).isEqualTo(3922);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_QUALIFICATION_NOT_EFFECTIVE.code()).isEqualTo(3923);
        assertThat(ScopeChangeErrorCode.SCOPE_CHANGE_REASON_REQUIRED.code()).isEqualTo(3924);
    }
}
