package com.sdp.common.audit;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCategory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class AuditErrorCodeTest {

    /**
     * 已经被占用的编号：原型“接口文档”页列出的开放接口错误码、页面接口的公共错误码（x1xx）、
     * 适配端口的错误码（x2xx，见 backend/README.md 的登记）。x3xx 留给了别的任务。
     */
    private static final Set<Integer> TAKEN = Set.of(
            1001, 1002, 1003, 1004, 1005, 1101, 1102, 1201,
            2001, 2002, 2003, 2004, 2005, 2101, 2102, 2103,
            3001, 3002, 3003, 3004, 3005, 3006, 3007, 3008, 3101, 3102, 3201, 3202,
            4001, 4201, 5001, 5002, 5201, 5202);

    @Test
    void 编号不重复_都在x4xx子段_不和已有的撞() {
        Set<Integer> codes = Arrays.stream(AuditErrorCode.values()).map(AuditErrorCode::code)
                .collect(Collectors.toSet());
        Set<Integer> common = Arrays.stream(CommonErrorCode.values()).map(CommonErrorCode::code)
                .collect(Collectors.toSet());

        assertThat(codes).hasSize(AuditErrorCode.values().length);
        for (AuditErrorCode code : AuditErrorCode.values()) {
            assertThat(code.code() % 1000).as(code.name() + " 应在 x4xx 子段").isBetween(400, 499);
            assertThat(TAKEN).as(code.name()).doesNotContain(code.code());
            assertThat(common).as(code.name()).doesNotContain(code.code());
        }
    }

    @Test
    void 都属于平台内部这一段_HTTP状态是5xx() {
        for (AuditErrorCode code : AuditErrorCode.values()) {
            assertThat(code.category()).as(code.name()).isEqualTo(ErrorCategory.INTERNAL);
            assertThat(code.httpStatus()).as(code.name()).isBetween(500, 599);
        }
        assertThat(AuditErrorCode.AUDIT_WRITE_FAILED.code()).isEqualTo(5401);
        assertThat(AuditErrorCode.QUERY_AUDIT_UNAVAILABLE.code()).isEqualTo(5402);
    }

    @Test
    void 对外的提示不为空_不带数字_不带内部细节() {
        for (AuditErrorCode code : AuditErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank()
                    .doesNotContainPattern("[0-9]")
                    .doesNotContain("审计库").doesNotContain("数据库").doesNotContain("Exception")
                    .doesNotContain("sdp_");
        }
    }

    @Test
    void 每个编号都登记在后端说明里() throws IOException {
        String readme = Files.readString(AuditCategoryTest.repoRoot().resolve("backend/README.md"),
                StandardCharsets.UTF_8);

        for (AuditErrorCode code : AuditErrorCode.values()) {
            assertThat(readme).as("backend/README.md 应当登记 " + code.code()).contains(String.valueOf(code.code()));
        }
        assertThat(readme).contains("x4xx");
    }
}
