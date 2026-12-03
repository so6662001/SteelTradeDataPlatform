package com.sdp.access.price;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessErrorCode;
import com.sdp.access.rule.UploadRuleErrorCode;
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

class PriceUploadErrorCodeTest {

    @Test
    void 编号不重复() {
        Set<Integer> seen = new HashSet<>();
        for (PriceUploadErrorCode code : PriceUploadErrorCode.values()) {
            assertThat(seen.add(code.code())).as(code.name() + " 的编号重复了").isTrue();
        }
    }

    @Test
    void 编号都在x9xx子段的70到79_都是业务状态类() {
        for (PriceUploadErrorCode code : PriceUploadErrorCode.values()) {
            assertThat(code.code() % 1000).as(code.name()).isBetween(970, 979);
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
        others.addAll(Arrays.asList(UploadRuleErrorCode.values()));
        Set<Integer> taken = new HashSet<>();
        others.forEach(code -> taken.add(code.code()));

        for (PriceUploadErrorCode code : PriceUploadErrorCode.values()) {
            assertThat(taken).as(code.name()).doesNotContain(code.code());
        }
    }

    @Test
    void HTTP状态_状态不对是409_填得不对是400() {
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_TRANSITION_NOT_ALLOWED.httpStatus()).isEqualTo(409);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_CONFLICT.httpStatus()).isEqualTo(409);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_TERMS_NOT_CONFIRMED.httpStatus()).isEqualTo(400);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_USAGE_NOT_AVAILABLE.httpStatus()).isEqualTo(409);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_NOT_ENABLED.httpStatus()).isEqualTo(409);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_SCOPE_INVALID.httpStatus()).isEqualTo(400);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_SAME_AS_CURRENT.httpStatus()).isEqualTo(400);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID.httpStatus()).isEqualTo(400);
        assertThat(PriceUploadErrorCode.PRICE_PURGE_RANGE_INVALID.httpStatus()).isEqualTo(400);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_NOT_APPLICABLE.httpStatus()).isEqualTo(409);
    }

    @Test
    void 对外的提示不为空_不带数字_不带内部细节() {
        for (PriceUploadErrorCode code : PriceUploadErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank().doesNotContainPattern("[0-9]")
                    .doesNotContain("货袋子").doesNotContain("替身").doesNotContain("Exception")
                    .doesNotContain("表").doesNotContain("SQL");
        }
    }

    @Test
    void 编号固定不变() {
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_TRANSITION_NOT_ALLOWED.code()).isEqualTo(3970);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_CONFLICT.code()).isEqualTo(3971);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_TERMS_NOT_CONFIRMED.code()).isEqualTo(3972);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_USAGE_NOT_AVAILABLE.code()).isEqualTo(3973);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_NOT_ENABLED.code()).isEqualTo(3974);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_SCOPE_INVALID.code()).isEqualTo(3975);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_SAME_AS_CURRENT.code()).isEqualTo(3976);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_REQUEST_INVALID.code()).isEqualTo(3977);
        assertThat(PriceUploadErrorCode.PRICE_PURGE_RANGE_INVALID.code()).isEqualTo(3978);
        assertThat(PriceUploadErrorCode.PRICE_UPLOAD_NOT_APPLICABLE.code()).isEqualTo(3979);
        assertThat(PriceUploadErrorCode.values()).hasSize(10);
    }
}
