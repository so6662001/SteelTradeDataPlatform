package com.sdp.common.params;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.auth.AuthErrorCode;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ParamErrorCodeTest {

    /** 原型“接口文档”页列出的开放接口错误码和适配端口的错误码（见 backend/README.md 的登记）。 */
    private static final Set<Integer> TAKEN = Set.of(
            1001, 1002, 1003, 1004, 1005, 1101, 1102, 1201,
            2001, 2002, 2003, 2004, 2005, 2101, 2102, 2103,
            3001, 3002, 3003, 3004, 3005, 3006, 3007, 3008, 3101, 3102, 3201, 3202,
            4001, 4201, 5001, 5002, 5201, 5202);

    @Test
    void 编号不重复_都在x5xx子段的30到59_不和已有的撞() {
        List<ErrorCode> others = new ArrayList<>();
        others.addAll(Arrays.asList(CommonErrorCode.values()));
        others.addAll(Arrays.asList(AuthErrorCode.values()));
        others.addAll(Arrays.asList(AuditErrorCode.values()));
        Set<Integer> taken = others.stream().map(ErrorCode::code).collect(Collectors.toSet());

        Set<Integer> codes = Arrays.stream(ParamErrorCode.values()).map(ParamErrorCode::code)
                .collect(Collectors.toSet());
        assertThat(codes).hasSize(ParamErrorCode.values().length);
        for (ParamErrorCode code : ParamErrorCode.values()) {
            assertThat(code.code() % 1000).as(code.name() + " 应在 x5xx 子段的 30 到 59").isBetween(530, 559);
            assertThat(TAKEN).as(code.name()).doesNotContain(code.code());
            assertThat(taken).as(code.name()).doesNotContain(code.code());
        }
    }

    @Test
    void 分段和HTTP状态对得上() {
        for (ParamErrorCode code : ParamErrorCode.values()) {
            int segment = code.code() / 1000;
            switch (segment) {
                case 1 -> assertThat(code.httpStatus()).as(code.name()).isEqualTo(403);
                case 2 -> assertThat(code.httpStatus()).as(code.name()).isEqualTo(400);
                case 3 -> assertThat(code.httpStatus()).as(code.name()).isIn(404, 409);
                case 5 -> assertThat(code.httpStatus()).as(code.name()).isBetween(500, 599);
                default -> throw new AssertionError(code.name() + " 不在用到的分段里");
            }
        }
        assertThat(ParamErrorCode.SELF_REVIEW_FORBIDDEN.code()).isEqualTo(1530);
        assertThat(ParamErrorCode.SELF_REVIEW_FORBIDDEN.httpStatus()).isEqualTo(403);
        assertThat(ParamErrorCode.PARAMS_UNAVAILABLE.code()).isEqualTo(5530);
        assertThat(ParamErrorCode.PARAMS_UNAVAILABLE.httpStatus()).isEqualTo(503);
    }

    @Test
    void 对外的提示不为空_不带数字_不带内部细节() {
        for (ParamErrorCode code : ParamErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank()
                    .doesNotContainPattern("[0-9]")
                    .doesNotContain("数据库").doesNotContain("缓存").doesNotContain("Exception")
                    .doesNotContain("sdp_").doesNotContain("param_");
        }
    }

    @Test
    void 每个编号都登记在后端说明里() {
        String readme = ParamRepoFiles.read("backend/README.md");
        for (ParamErrorCode code : ParamErrorCode.values()) {
            assertThat(readme).as("backend/README.md 应当登记 " + code.code())
                    .contains("| " + code.code() + " | " + code.httpStatus() + " |");
        }
    }
}
