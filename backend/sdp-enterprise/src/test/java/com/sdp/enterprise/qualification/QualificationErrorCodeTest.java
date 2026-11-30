package com.sdp.enterprise.qualification;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.auth.AuthErrorCode;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCategory;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.notify.NotifyErrorCode;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.admission.AdmissionErrorCode;
import com.sdp.ports.PortErrorCode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class QualificationErrorCodeTest {

    @Test
    void 编号不重复_连续占满x7xx子段后两位50到69() {
        Set<Integer> seen = new HashSet<>();
        for (QualificationErrorCode code : QualificationErrorCode.values()) {
            assertThat(seen.add(code.code())).as(code.name() + " 的编号重复了").isTrue();
            assertThat(code.code()).as(code.name()).isBetween(3750, 3769);
            assertThat(code.category()).as(code.name()).isEqualTo(ErrorCategory.BUSINESS_STATE);
        }
        assertThat(QualificationErrorCode.values()).hasSize(20);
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
        others.addAll(Arrays.asList(AdmissionErrorCode.values()));
        Set<Integer> taken = new HashSet<>();
        others.forEach(code -> taken.add(code.code()));
        for (QualificationErrorCode code : QualificationErrorCode.values()) {
            assertThat(taken).as(code.name()).doesNotContain(code.code());
        }
    }

    @Test
    void HTTP状态_没有资格是403_找不到是404_状态不对是409_填得不对是400() {
        for (QualificationErrorCode code : QualificationErrorCode.values()) {
            assertThat(code.httpStatus()).as(code.name()).isIn(400, 403, 404, 409);
        }
        assertThat(QualificationErrorCode.QUALIFICATION_REQUIRED.httpStatus()).isEqualTo(403);
        assertThat(QualificationErrorCode.QUALIFICATION_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(QualificationErrorCode.QUALIFICATION_APPLICATION_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED.httpStatus()).isEqualTo(409);
        assertThat(QualificationErrorCode.QUALIFICATION_STATUS_CONFLICT.httpStatus()).isEqualTo(409);
        assertThat(QualificationErrorCode.QUALIFICATION_SECOND_REVIEWER_SAME.httpStatus()).isEqualTo(409);
        assertThat(QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID.httpStatus()).isEqualTo(400);
        assertThat(QualificationErrorCode.QUALIFICATION_BASIS_REQUIRED.httpStatus()).isEqualTo(400);
    }

    @Test
    void 对外的提示不为空_不带数字_不带内部细节() {
        for (QualificationErrorCode code : QualificationErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank().doesNotContainPattern("[0-9]")
                    .doesNotContain("货袋子").doesNotContain("替身").doesNotContain("Exception")
                    .doesNotContain("SQL");
        }
    }

    @Test
    void 编号固定不变() {
        assertThat(QualificationErrorCode.QUALIFICATION_REQUIRED.code()).isEqualTo(3750);
        assertThat(QualificationErrorCode.QUALIFICATION_NOT_FOUND.code()).isEqualTo(3751);
        assertThat(QualificationErrorCode.QUALIFICATION_APPLICATION_NOT_FOUND.code()).isEqualTo(3752);
        assertThat(QualificationErrorCode.QUALIFICATION_TRANSITION_NOT_ALLOWED.code()).isEqualTo(3753);
        assertThat(QualificationErrorCode.QUALIFICATION_STATUS_CONFLICT.code()).isEqualTo(3754);
        assertThat(QualificationErrorCode.QUALIFICATION_CATEGORY_INVALID.code()).isEqualTo(3755);
        assertThat(QualificationErrorCode.QUALIFICATION_PRODUCT_INVALID.code()).isEqualTo(3756);
        assertThat(QualificationErrorCode.QUALIFICATION_MATERIAL_MISSING.code()).isEqualTo(3757);
        assertThat(QualificationErrorCode.QUALIFICATION_MATERIAL_INVALID.code()).isEqualTo(3758);
        assertThat(QualificationErrorCode.QUALIFICATION_BRAND_INVALID.code()).isEqualTo(3759);
        assertThat(QualificationErrorCode.QUALIFICATION_COMMITMENT_REQUIRED.code()).isEqualTo(3760);
        assertThat(QualificationErrorCode.QUALIFICATION_BASIS_REQUIRED.code()).isEqualTo(3761);
        assertThat(QualificationErrorCode.QUALIFICATION_REVIEW_INCOMPLETE.code()).isEqualTo(3762);
        assertThat(QualificationErrorCode.QUALIFICATION_SECOND_REVIEWER_SAME.code()).isEqualTo(3763);
        assertThat(QualificationErrorCode.QUALIFICATION_BRAND_CONFLICT.code()).isEqualTo(3764);
        assertThat(QualificationErrorCode.QUALIFICATION_VALID_TO_INVALID.code()).isEqualTo(3765);
        assertThat(QualificationErrorCode.QUALIFICATION_RENEWAL_IN_PROGRESS.code()).isEqualTo(3766);
        assertThat(QualificationErrorCode.QUALIFICATION_MATERIAL_FILE_INVALID.code()).isEqualTo(3767);
        assertThat(QualificationErrorCode.QUALIFICATION_MATERIAL_ITEM_INVALID.code()).isEqualTo(3768);
        assertThat(QualificationErrorCode.QUALIFICATION_MATERIAL_ITEM_CONFLICT.code()).isEqualTo(3769);
    }
}
