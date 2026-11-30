package com.sdp.enterprise.admission;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.auth.AuthErrorCode;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCategory;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.notify.NotifyErrorCode;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.ports.PortErrorCode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AdmissionErrorCodeTest {

    @Test
    void 编号不重复() {
        Set<Integer> seen = new HashSet<>();
        for (AdmissionErrorCode code : AdmissionErrorCode.values()) {
            assertThat(seen.add(code.code())).as(code.name() + " 的编号重复了").isTrue();
        }
    }

    @Test
    void 编号都在x6xx子段的40到59_都是业务状态类() {
        for (AdmissionErrorCode code : AdmissionErrorCode.values()) {
            assertThat(code.code()).as(code.name()).isBetween(3640, 3659);
            assertThat(code.category()).as(code.name()).isEqualTo(ErrorCategory.BUSINESS_STATE);
        }
    }

    @Test
    void 不和别的模块已经登记的错误码撞号() {
        List<ErrorCode> others = new ArrayList<>();
        others.addAll(Arrays.asList(CommonErrorCode.values()));
        others.addAll(Arrays.asList(PortErrorCode.values()));
        others.addAll(Arrays.asList(AuthErrorCode.values()));
        others.addAll(Arrays.asList(AuditErrorCode.values()));
        others.addAll(Arrays.asList(NotifyErrorCode.values()));
        others.addAll(Arrays.asList(EnterpriseErrorCode.values()));
        Set<Integer> taken = new HashSet<>();
        others.forEach(code -> taken.add(code.code()));

        for (AdmissionErrorCode code : AdmissionErrorCode.values()) {
            assertThat(taken).as(code.name()).doesNotContain(code.code());
        }
    }

    @Test
    void HTTP状态_找不到是404_状态不对是409_填得不对是400() {
        for (AdmissionErrorCode code : AdmissionErrorCode.values()) {
            assertThat(code.httpStatus()).as(code.name()).isIn(400, 404, 409);
        }
        assertThat(AdmissionErrorCode.ADMISSION_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED.httpStatus()).isEqualTo(409);
        assertThat(AdmissionErrorCode.ADMISSION_STATUS_CONFLICT.httpStatus()).isEqualTo(409);
        assertThat(AdmissionErrorCode.ADMISSION_CATEGORY_INVALID.httpStatus()).isEqualTo(400);
        assertThat(AdmissionErrorCode.AGREEMENT_NOT_ACKNOWLEDGED.httpStatus()).isEqualTo(400);
    }

    @Test
    void 对外的提示不为空_不带数字_不带内部细节() {
        for (AdmissionErrorCode code : AdmissionErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank().doesNotContainPattern("[0-9]")
                    .doesNotContain("货袋子").doesNotContain("替身").doesNotContain("Exception")
                    .doesNotContain("表").doesNotContain("SQL");
        }
    }

    @Test
    void 编号固定不变() {
        assertThat(AdmissionErrorCode.ADMISSION_NOT_FOUND.code()).isEqualTo(3640);
        assertThat(AdmissionErrorCode.ADMISSION_TRANSITION_NOT_ALLOWED.code()).isEqualTo(3641);
        assertThat(AdmissionErrorCode.ADMISSION_STATUS_CONFLICT.code()).isEqualTo(3642);
        assertThat(AdmissionErrorCode.ADMISSION_CATEGORY_INVALID.code()).isEqualTo(3643);
        assertThat(AdmissionErrorCode.ADMISSION_MAIN_CATEGORY_INVALID.code()).isEqualTo(3644);
        assertThat(AdmissionErrorCode.ADMISSION_NO_ACCEPTED_CATEGORY.code()).isEqualTo(3645);
        assertThat(AdmissionErrorCode.ADMISSION_FORM_NOT_ADMITTED.code()).isEqualTo(3646);
        assertThat(AdmissionErrorCode.ADMISSION_AGREEMENT_NOT_CONFIRMED.code()).isEqualTo(3647);
        assertThat(AdmissionErrorCode.ADMISSION_INTENT_NOT_APPLICABLE.code()).isEqualTo(3648);
        assertThat(AdmissionErrorCode.ADMISSION_DEFER_NOT_APPLICABLE.code()).isEqualTo(3649);
        assertThat(AdmissionErrorCode.ADMISSION_SCOPE_NOT_OPENED.code()).isEqualTo(3650);
        assertThat(AdmissionErrorCode.ADMISSION_SUPPLEMENT_REQUIRED.code()).isEqualTo(3651);
        assertThat(AdmissionErrorCode.ADMISSION_REASON_REQUIRED.code()).isEqualTo(3652);
        assertThat(AdmissionErrorCode.AGREEMENT_NOT_PUBLISHED.code()).isEqualTo(3653);
        assertThat(AdmissionErrorCode.AGREEMENT_VERSION_OUTDATED.code()).isEqualTo(3654);
        assertThat(AdmissionErrorCode.AGREEMENT_NOT_ACKNOWLEDGED.code()).isEqualTo(3655);
        assertThat(AdmissionErrorCode.ONBOARDING_STEP_NOT_AVAILABLE.code()).isEqualTo(3656);
        assertThat(AdmissionErrorCode.ADMISSION_SCALE_TIER_MISMATCH.code()).isEqualTo(3659);
        assertThat(AdmissionErrorCode.values()).hasSize(18);
    }
}
