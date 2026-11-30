package com.sdp.access;

import static org.assertj.core.api.Assertions.assertThat;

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

class AccessErrorCodeTest {

    @Test
    void 编号不重复() {
        Set<Integer> seen = new HashSet<>();
        for (AccessErrorCode code : AccessErrorCode.values()) {
            assertThat(seen.add(code.code())).as(code.name() + " 的编号重复了").isTrue();
        }
    }

    @Test
    void 编号都在x8xx子段的40到69() {
        for (AccessErrorCode code : AccessErrorCode.values()) {
            assertThat(code.code() % 1000).as(code.name()).isBetween(840, 869);
            assertThat(code.category()).as(code.name()).isIn(ErrorCategory.BUSINESS_STATE, ErrorCategory.INTERNAL);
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
        Set<Integer> taken = new HashSet<>();
        others.forEach(code -> taken.add(code.code()));

        for (AccessErrorCode code : AccessErrorCode.values()) {
            assertThat(taken).as(code.name()).doesNotContain(code.code());
        }
    }

    @Test
    void HTTP状态_找不到是404_状态不对是409_填得不对是400_内部的是500() {
        for (AccessErrorCode code : AccessErrorCode.values()) {
            if (code.category() == ErrorCategory.INTERNAL) {
                assertThat(code.httpStatus()).as(code.name()).isEqualTo(500);
            } else {
                assertThat(code.httpStatus()).as(code.name()).isIn(400, 404, 409);
            }
        }
        assertThat(AccessErrorCode.ACCESS_APP_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(AccessErrorCode.ACCESS_APP_TRANSITION_NOT_ALLOWED.httpStatus()).isEqualTo(409);
        assertThat(AccessErrorCode.ACCESS_APP_STATUS_CONFLICT.httpStatus()).isEqualTo(409);
        assertThat(AccessErrorCode.ACCESS_ADMISSION_REQUIRED.httpStatus()).isEqualTo(409);
        assertThat(AccessErrorCode.ACCESS_WHITELIST_INVALID.httpStatus()).isEqualTo(400);
    }

    @Test
    void 对外的提示不为空_不带数字_不带内部细节() {
        for (AccessErrorCode code : AccessErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank().doesNotContainPattern("[0-9]")
                    .doesNotContain("货袋子").doesNotContain("替身").doesNotContain("Exception")
                    .doesNotContain("表").doesNotContain("SQL").doesNotContain("sk_");
        }
    }

    @Test
    void 编号固定不变() {
        assertThat(AccessErrorCode.ACCESS_APP_NOT_FOUND.code()).isEqualTo(3840);
        assertThat(AccessErrorCode.ACCESS_APP_TRANSITION_NOT_ALLOWED.code()).isEqualTo(3841);
        assertThat(AccessErrorCode.ACCESS_APP_STATUS_CONFLICT.code()).isEqualTo(3842);
        assertThat(AccessErrorCode.ACCESS_ADMISSION_REQUIRED.code()).isEqualTo(3843);
        assertThat(AccessErrorCode.ACCESS_APP_NAME_INVALID.code()).isEqualTo(3844);
        assertThat(AccessErrorCode.ACCESS_SOURCE_SYSTEM_INVALID.code()).isEqualTo(3845);
        assertThat(AccessErrorCode.ACCESS_SOURCE_SYSTEM_TAKEN.code()).isEqualTo(3846);
        assertThat(AccessErrorCode.ACCESS_APP_LIMIT_REACHED.code()).isEqualTo(3847);
        assertThat(AccessErrorCode.ACCESS_VALIDITY_INVALID.code()).isEqualTo(3848);
        assertThat(AccessErrorCode.ACCESS_PARALLEL_DAYS_INVALID.code()).isEqualTo(3849);
        assertThat(AccessErrorCode.ACCESS_WHITELIST_INVALID.code()).isEqualTo(3850);
        assertThat(AccessErrorCode.ACCESS_WHITELIST_TOO_MANY.code()).isEqualTo(3851);
        assertThat(AccessErrorCode.ACCESS_WHITELIST_EMPTY.code()).isEqualTo(3852);
        assertThat(AccessErrorCode.ACCESS_REASON_REQUIRED.code()).isEqualTo(3853);
        assertThat(AccessErrorCode.ACCESS_DISABLED_BY_OPERATOR.code()).isEqualTo(3854);
        assertThat(AccessErrorCode.ACCESS_DISABLED_BY_ENTERPRISE.code()).isEqualTo(3855);
        assertThat(AccessErrorCode.ACCESS_LOG_FILTER_INVALID.code()).isEqualTo(3856);
        assertThat(AccessErrorCode.ACCESS_SECRET_VAULT_FAILED.code()).isEqualTo(5840);
        assertThat(AccessErrorCode.values()).hasSize(18);
    }
}
