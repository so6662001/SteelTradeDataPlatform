package com.sdp.enterprise.listing;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.auth.AuthErrorCode;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCategory;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.notify.NotifyErrorCode;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.admission.AdmissionErrorCode;
import com.sdp.ports.PortErrorCode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ListingErrorCodeTest {

    @Test
    void 编号不重复() {
        Set<Integer> seen = new HashSet<>();
        for (ListingErrorCode code : ListingErrorCode.values()) {
            assertThat(seen.add(code.code())).as(code.name() + " 的编号重复了").isTrue();
        }
    }

    @Test
    void 编号都在x7xx子段的70到89_都是业务状态类() {
        for (ListingErrorCode code : ListingErrorCode.values()) {
            assertThat(code.code()).as(code.name()).isBetween(3770, 3789);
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
        others.addAll(Arrays.asList(ParamErrorCode.values()));
        others.addAll(Arrays.asList(EnterpriseErrorCode.values()));
        others.addAll(Arrays.asList(AdmissionErrorCode.values()));
        Set<Integer> taken = new HashSet<>();
        others.forEach(code -> taken.add(code.code()));

        for (ListingErrorCode code : ListingErrorCode.values()) {
            assertThat(taken).as(code.name()).doesNotContain(code.code());
        }
    }

    @Test
    void HTTP状态_找不到是404_状态不对是409_填得不对是400() {
        for (ListingErrorCode code : ListingErrorCode.values()) {
            assertThat(code.httpStatus()).as(code.name()).isIn(400, 404, 409);
        }
        assertThat(ListingErrorCode.LISTING_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(ListingErrorCode.DECLARATION_CHECK_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED.httpStatus()).isEqualTo(409);
        assertThat(ListingErrorCode.LISTING_STATUS_CONFLICT.httpStatus()).isEqualTo(409);
        assertThat(ListingErrorCode.LISTING_ADMISSION_REQUIRED.httpStatus()).isEqualTo(409);
        assertThat(ListingErrorCode.LISTING_ENTERPRISE_EXITED.httpStatus()).isEqualTo(409);
        assertThat(ListingErrorCode.DECLARATION_CHECK_CONFLICT.httpStatus()).isEqualTo(409);
        assertThat(ListingErrorCode.DECLARATION_CHECK_CLOSED.httpStatus()).isEqualTo(409);
        assertThat(ListingErrorCode.LISTING_CATEGORY_INVALID.httpStatus()).isEqualTo(400);
        assertThat(ListingErrorCode.LISTING_CONFIRM_REQUIRED.httpStatus()).isEqualTo(400);
    }

    @Test
    void 对外的提示不为空_不带数字_不带内部细节() {
        for (ListingErrorCode code : ListingErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank().doesNotContainPattern("[0-9]")
                    .doesNotContain("货袋子").doesNotContain("替身").doesNotContain("Exception")
                    .doesNotContain("表").doesNotContain("SQL");
        }
    }

    @Test
    void 编号固定不变() {
        assertThat(ListingErrorCode.LISTING_NOT_FOUND.code()).isEqualTo(3770);
        assertThat(ListingErrorCode.LISTING_TRANSITION_NOT_ALLOWED.code()).isEqualTo(3771);
        assertThat(ListingErrorCode.LISTING_STATUS_CONFLICT.code()).isEqualTo(3772);
        assertThat(ListingErrorCode.LISTING_ADMISSION_REQUIRED.code()).isEqualTo(3773);
        assertThat(ListingErrorCode.LISTING_MODE_INVALID.code()).isEqualTo(3774);
        assertThat(ListingErrorCode.LISTING_TARGET_INVALID.code()).isEqualTo(3775);
        assertThat(ListingErrorCode.LISTING_CONFIRM_REQUIRED.code()).isEqualTo(3776);
        assertThat(ListingErrorCode.LISTING_CATEGORY_INVALID.code()).isEqualTo(3777);
        assertThat(ListingErrorCode.LISTING_MAIN_CATEGORY_INVALID.code()).isEqualTo(3778);
        assertThat(ListingErrorCode.LISTING_SCALE_BAND_INVALID.code()).isEqualTo(3779);
        assertThat(ListingErrorCode.LISTING_REGION_INVALID.code()).isEqualTo(3780);
        assertThat(ListingErrorCode.LISTING_BRAND_INVALID.code()).isEqualTo(3781);
        assertThat(ListingErrorCode.LISTING_REASON_REQUIRED.code()).isEqualTo(3782);
        assertThat(ListingErrorCode.LISTING_ENTERPRISE_EXITED.code()).isEqualTo(3783);
        assertThat(ListingErrorCode.DECLARATION_CHECK_NOT_FOUND.code()).isEqualTo(3784);
        assertThat(ListingErrorCode.DECLARATION_CHECK_CONFLICT.code()).isEqualTo(3785);
        assertThat(ListingErrorCode.DECLARATION_CHECK_NOTE_REQUIRED.code()).isEqualTo(3786);
        assertThat(ListingErrorCode.DECLARATION_CHECK_CLOSED.code()).isEqualTo(3787);
        assertThat(ListingErrorCode.values()).hasSize(18);
    }
}
