package com.sdp.params.disclosure;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.auth.AuthErrorCode;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCategory;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** T-M4-24、T-M4-25 新增的两个错误码：号段 3980 至 3989。 */
class DisclosureRuleErrorCodeTest {

    @Test
    void 编号不重复_都在3980到3989_不和已有的撞() {
        Set<Integer> taken = new HashSet<>();
        for (ErrorCode[] group : new ErrorCode[][] {CommonErrorCode.values(), AuthErrorCode.values(),
                AuditErrorCode.values(), ParamErrorCode.values(), DisclosureParamErrorCode.values()}) {
            Arrays.stream(group).map(ErrorCode::code).forEach(taken::add);
        }
        Set<Integer> own = new HashSet<>();
        for (DisclosureRuleErrorCode code : DisclosureRuleErrorCode.values()) {
            assertThat(code.code()).as(code.name()).isBetween(3980, 3989);
            assertThat(taken).as(code.name()).doesNotContain(code.code());
            assertThat(own.add(code.code())).as(code.name() + " 重号").isTrue();
        }
        assertThat(DisclosureRuleErrorCode.SUB_PRODUCT_REGION_NOT_NATIONAL.code()).isEqualTo(3980);
        assertThat(DisclosureRuleErrorCode.WHOLE_PERIOD_FINER_THAN_DEFAULT.code()).isEqualTo(3981);
    }

    @Test
    void 都是业务状态类的拒绝_HTTP状态409() {
        for (DisclosureRuleErrorCode code : DisclosureRuleErrorCode.values()) {
            assertThat(code.category()).as(code.name()).isEqualTo(ErrorCategory.BUSINESS_STATE);
            assertThat(code.httpStatus()).as(code.name()).isEqualTo(409);
        }
    }

    @Test
    void 对外的提示说得清为什么不行_不带数字_不带内部细节() {
        assertThat(DisclosureRuleErrorCode.SUB_PRODUCT_REGION_NOT_NATIONAL.message()).contains("只能选全国")
                .contains("省").contains("地级市");
        assertThat(DisclosureRuleErrorCode.WHOLE_PERIOD_FINER_THAN_DEFAULT.message()).contains("整周期")
                .contains("全平台默认值").contains("更细");
        for (DisclosureRuleErrorCode code : DisclosureRuleErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank()
                    .doesNotContainPattern("[0-9]")
                    .doesNotContain("数据库").doesNotContain("Exception").doesNotContain("disclosure_")
                    .doesNotContain("sdp_");
        }
    }

    @Test
    void 每个编号都登记在后端说明里() throws IOException {
        String readme = Files.readString(SdpTestEnv.get().repoRoot().resolve("backend/README.md"),
                StandardCharsets.UTF_8);

        for (DisclosureRuleErrorCode code : DisclosureRuleErrorCode.values()) {
            assertThat(readme).as("backend/README.md 应当登记 " + code.code()).contains(String.valueOf(code.code()));
        }
    }
}
