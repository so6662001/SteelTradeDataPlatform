package com.sdp.common.notify;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCategory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class NotifyErrorCodeTest {

    @Test
    void 编号不重复_都在x5xx子段的01到29_不和公共错误码撞() {
        Set<Integer> codes = Arrays.stream(NotifyErrorCode.values()).map(NotifyErrorCode::code)
                .collect(Collectors.toSet());
        Set<Integer> common = Arrays.stream(CommonErrorCode.values()).map(CommonErrorCode::code)
                .collect(Collectors.toSet());

        assertThat(codes).hasSize(NotifyErrorCode.values().length);
        for (NotifyErrorCode code : NotifyErrorCode.values()) {
            assertThat(code.code() % 1000).as(code.name() + " 应在 x5xx 子段的 01 至 29").isBetween(501, 529);
            assertThat(common).as(code.name()).doesNotContain(code.code());
        }
    }

    @Test
    void 页面会遇到的是业务状态这一段_发布被拒是平台内部这一段() {
        for (NotifyErrorCode code : NotifyErrorCode.values()) {
            if (code == NotifyErrorCode.PUBLISH_REJECTED) {
                assertThat(code.category()).isEqualTo(ErrorCategory.INTERNAL);
                assertThat(code.httpStatus()).isBetween(500, 599);
            } else {
                assertThat(code.category()).as(code.name()).isEqualTo(ErrorCategory.BUSINESS_STATE);
                assertThat(code.httpStatus()).as(code.name()).isBetween(400, 499);
            }
        }
        assertThat(NotifyErrorCode.EVENT_NOT_FOUND.code()).isEqualTo(3501);
        assertThat(NotifyErrorCode.CHANNEL_NOT_CONFIGURABLE.code()).isEqualTo(3502);
        assertThat(NotifyErrorCode.TEMPLATE_UNKNOWN_VARIABLE.code()).isEqualTo(3503);
        assertThat(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED.code()).isEqualTo(3504);
        assertThat(NotifyErrorCode.TEMPLATE_VERSION_CONFLICT.code()).isEqualTo(3505);
        assertThat(NotifyErrorCode.PUBLISH_REJECTED.code()).isEqualTo(5501);
    }

    @Test
    void 对外的提示不为空_不带数字_不带内部细节() {
        for (NotifyErrorCode code : NotifyErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank().doesNotContainPattern("[0-9]")
                    .doesNotContain("数据库").doesNotContain("Exception").doesNotContain("sdp_")
                    .doesNotContain("notify_").doesNotContain("发件箱");
        }
    }

    @Test
    void 每个编号都登记在后端说明里() throws IOException {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null && !Files.isDirectory(dir.resolve("docs/prd"))) {
            dir = dir.getParent();
        }
        assertThat(dir).isNotNull();
        String readme = Files.readString(dir.resolve("backend/README.md"), StandardCharsets.UTF_8);

        for (NotifyErrorCode code : NotifyErrorCode.values()) {
            assertThat(readme).as("backend/README.md 应当登记 " + code.code()).contains(String.valueOf(code.code()));
        }
        assertThat(readme).contains("x5xx");
    }
}
