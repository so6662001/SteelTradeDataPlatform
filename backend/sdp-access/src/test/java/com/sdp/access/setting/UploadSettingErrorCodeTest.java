package com.sdp.access.setting;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessErrorCode;
import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.auth.AuthErrorCode;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCategory;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.notify.NotifyErrorCode;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.ports.PortErrorCode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class UploadSettingErrorCodeTest {

    @Test
    void 编号不重复() {
        Set<Integer> seen = new HashSet<>();
        for (UploadSettingErrorCode code : UploadSettingErrorCode.values()) {
            assertThat(seen.add(code.code())).as(code.name() + " 的编号重复了").isTrue();
        }
    }

    @Test
    void 编号都在x9xx子段的40到59_都是业务状态类() {
        for (UploadSettingErrorCode code : UploadSettingErrorCode.values()) {
            assertThat(code.code() % 1000).as(code.name()).isBetween(940, 959);
            assertThat(code.category()).as(code.name()).isEqualTo(ErrorCategory.BUSINESS_STATE);
        }
    }

    @Test
    void 不和这个模块看得见的别的错误码撞号() {
        List<ErrorCode> others = new ArrayList<>();
        others.addAll(Arrays.asList(CommonErrorCode.values()));
        others.addAll(Arrays.asList(PortErrorCode.values()));
        others.addAll(Arrays.asList(AuthErrorCode.values()));
        others.addAll(Arrays.asList(AuditErrorCode.values()));
        others.addAll(Arrays.asList(NotifyErrorCode.values()));
        others.addAll(Arrays.asList(ParamErrorCode.values()));
        others.addAll(Arrays.asList(AccessErrorCode.values()));
        Set<Integer> taken = new HashSet<>();
        others.forEach(code -> taken.add(code.code()));

        for (UploadSettingErrorCode code : UploadSettingErrorCode.values()) {
            assertThat(taken).as(code.name()).doesNotContain(code.code());
        }
    }

    @Test
    void HTTP状态_找不到是404_状态不对是409_填得不对是400() {
        for (UploadSettingErrorCode code : UploadSettingErrorCode.values()) {
            assertThat(code.httpStatus()).as(code.name()).isIn(400, 404, 409);
        }
        assertThat(UploadSettingErrorCode.UPLOAD_SETTING_SOURCE_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_TRANSITION_NOT_ALLOWED.httpStatus()).isEqualTo(409);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_CONFLICT.httpStatus()).isEqualTo(409);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_EFFECTIVE_DATE_TOO_EARLY.httpStatus()).isEqualTo(400);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_SAME_AS_CURRENT.httpStatus()).isEqualTo(400);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_PENDING_EXISTS.httpStatus()).isEqualTo(409);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_LIMIT_REACHED.httpStatus()).isEqualTo(409);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_CANCEL_TOO_LATE.httpStatus()).isEqualTo(409);
        assertThat(UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID.httpStatus()).isEqualTo(400);
        assertThat(UploadSettingErrorCode.SPEC_WRITING_PRODUCT_NOT_SUPPORTED.httpStatus()).isEqualTo(400);
        assertThat(UploadSettingErrorCode.SPEC_WRITING_SAME_AS_CURRENT.httpStatus()).isEqualTo(400);
        assertThat(UploadSettingErrorCode.SPEC_WRITING_CONFLICT.httpStatus()).isEqualTo(409);
    }

    @Test
    void 对外的提示不为空_不带数字_不带内部细节() {
        for (UploadSettingErrorCode code : UploadSettingErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank().doesNotContainPattern("[0-9]")
                    .doesNotContain("货袋子").doesNotContain("替身").doesNotContain("Exception")
                    .doesNotContain("表").doesNotContain("SQL");
        }
    }

    @Test
    void 编号固定不变() {
        assertThat(UploadSettingErrorCode.UPLOAD_SETTING_SOURCE_NOT_FOUND.code()).isEqualTo(3940);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_NOT_FOUND.code()).isEqualTo(3941);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_TRANSITION_NOT_ALLOWED.code()).isEqualTo(3942);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_CONFLICT.code()).isEqualTo(3943);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_EFFECTIVE_DATE_TOO_EARLY.code()).isEqualTo(3944);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_SAME_AS_CURRENT.code()).isEqualTo(3945);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_PENDING_EXISTS.code()).isEqualTo(3946);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_SWITCH_LIMIT_REACHED.code()).isEqualTo(3947);
        assertThat(UploadSettingErrorCode.UPLOAD_GRAIN_CANCEL_TOO_LATE.code()).isEqualTo(3948);
        assertThat(UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID.code()).isEqualTo(3949);
        assertThat(UploadSettingErrorCode.SPEC_WRITING_PRODUCT_NOT_SUPPORTED.code()).isEqualTo(3950);
        assertThat(UploadSettingErrorCode.SPEC_WRITING_SAME_AS_CURRENT.code()).isEqualTo(3951);
        assertThat(UploadSettingErrorCode.SPEC_WRITING_CONFLICT.code()).isEqualTo(3952);
        assertThat(UploadSettingErrorCode.values()).hasSize(13);
    }
}
