package com.sdp.access.rule;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessErrorCode;
import com.sdp.access.setting.UploadSettingErrorCode;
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

class UploadRuleErrorCodeTest {

    @Test
    void 编号不重复() {
        Set<Integer> seen = new HashSet<>();
        for (UploadRuleErrorCode code : UploadRuleErrorCode.values()) {
            assertThat(seen.add(code.code())).as(code.name() + " 的编号重复了").isTrue();
        }
    }

    @Test
    void 编号都在x9xx子段的60到69_都是业务状态类() {
        for (UploadRuleErrorCode code : UploadRuleErrorCode.values()) {
            assertThat(code.code() % 1000).as(code.name()).isBetween(960, 969);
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
        others.addAll(Arrays.asList(UploadSettingErrorCode.values()));
        Set<Integer> taken = new HashSet<>();
        others.forEach(code -> taken.add(code.code()));

        for (UploadRuleErrorCode code : UploadRuleErrorCode.values()) {
            assertThat(taken).as(code.name()).doesNotContain(code.code());
        }
    }

    @Test
    void HTTP状态_找不到是404_状态不对是409_填得不对是400() {
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_VERSION_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_DRAFT_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_TRANSITION_NOT_ALLOWED.httpStatus()).isEqualTo(409);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_CONFLICT.httpStatus()).isEqualTo(409);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_TRIAL_REQUIRED.httpStatus()).isEqualTo(409);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_PENDING_EXISTS.httpStatus()).isEqualTo(409);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_CANCEL_TOO_LATE.httpStatus()).isEqualTo(409);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_EFFECTIVE_TIME_INVALID.httpStatus()).isEqualTo(400);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID.httpStatus()).isEqualTo(400);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_CONDITION_INVALID.httpStatus()).isEqualTo(400);
    }

    @Test
    void 对外的提示不为空_不带数字_不带内部细节() {
        for (UploadRuleErrorCode code : UploadRuleErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank().doesNotContainPattern("[0-9]")
                    .doesNotContain("货袋子").doesNotContain("替身").doesNotContain("Exception")
                    .doesNotContain("表").doesNotContain("SQL");
        }
    }

    @Test
    void 编号固定不变() {
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_VERSION_NOT_FOUND.code()).isEqualTo(3960);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_DRAFT_NOT_FOUND.code()).isEqualTo(3961);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_TRANSITION_NOT_ALLOWED.code()).isEqualTo(3962);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_CONFLICT.code()).isEqualTo(3963);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_TRIAL_REQUIRED.code()).isEqualTo(3964);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_PENDING_EXISTS.code()).isEqualTo(3965);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_CANCEL_TOO_LATE.code()).isEqualTo(3966);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_EFFECTIVE_TIME_INVALID.code()).isEqualTo(3967);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID.code()).isEqualTo(3968);
        assertThat(UploadRuleErrorCode.UPLOAD_RULE_CONDITION_INVALID.code()).isEqualTo(3969);
        assertThat(UploadRuleErrorCode.values()).hasSize(10);
    }
}
