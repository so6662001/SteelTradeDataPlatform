package com.sdp.masterdata.change;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditErrorCode;
import com.sdp.common.auth.AuthErrorCode;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCategory;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.notify.NotifyErrorCode;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.masterdata.category.CategoryErrorCode;
import com.sdp.masterdata.dimension.DimensionErrorCode;
import com.sdp.masterdata.material.MaterialErrorCode;
import com.sdp.masterdata.region.RegionErrorCode;
import com.sdp.ports.PortErrorCode;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class MasterChangeErrorCodeTest {

    /** 原型“接口文档”页列出的开放接口错误码：编号不能被占用。 */
    private static final Set<Integer> PROTOTYPE = Set.of(
            1001, 1002, 1003, 1004, 1005, 2001, 2002, 2003, 2004, 2005,
            3001, 3002, 3003, 3004, 3005, 3006, 3007, 3008, 4001, 5001, 5002);

    @Test
    void 编号不重复_都在x8xx子段的01到19_不和已有的撞() {
        Set<Integer> taken = new HashSet<>(PROTOTYPE);
        for (ErrorCode[] group : new ErrorCode[][] {CommonErrorCode.values(), AuthErrorCode.values(),
                AuditErrorCode.values(), PortErrorCode.values(), NotifyErrorCode.values(), ParamErrorCode.values(),
                RegionErrorCode.values(), CategoryErrorCode.values(), DimensionErrorCode.values(),
                MaterialErrorCode.values()}) {
            Arrays.stream(group).map(ErrorCode::code).forEach(taken::add);
        }
        Set<Integer> codes = Arrays.stream(MasterChangeErrorCode.values()).map(MasterChangeErrorCode::code)
                .collect(Collectors.toSet());

        assertThat(codes).hasSize(MasterChangeErrorCode.values().length);
        for (MasterChangeErrorCode code : MasterChangeErrorCode.values()) {
            assertThat(code.code() % 1000).as(code.name() + " 应在 x8xx 子段的 01 到 19").isBetween(801, 819);
            assertThat(taken).as(code.name()).doesNotContain(code.code());
        }
    }

    @Test
    void 分段和HTTP状态对得上() {
        for (MasterChangeErrorCode code : MasterChangeErrorCode.values()) {
            if (code.code() < 3000) {
                assertThat(code.category()).as(code.name()).isEqualTo(ErrorCategory.REQUEST_FORMAT);
                assertThat(code.httpStatus()).as(code.name()).isEqualTo(400);
            } else {
                assertThat(code.category()).as(code.name()).isEqualTo(ErrorCategory.BUSINESS_STATE);
                assertThat(code.httpStatus()).as(code.name()).isIn(404, 409);
                assertThat(code.httpStatus() == 404).as(code.name() + "：找不到的才是 404")
                        .isEqualTo(code.name().endsWith("_NOT_FOUND"));
            }
        }
    }

    @Test
    void 对外的提示不为空_不带数字_不带内部细节() {
        for (MasterChangeErrorCode code : MasterChangeErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank()
                    .doesNotContainPattern("[0-9]")
                    .doesNotContain("数据库").doesNotContain("Exception").doesNotContain("md_").doesNotContain("sdp_")
                    .doesNotContain("master_change");
        }
    }

    @Test
    void 每个编号都登记在后端说明里() throws IOException {
        String readme = Files.readString(SdpTestEnv.get().repoRoot().resolve("backend/README.md"),
                StandardCharsets.UTF_8);

        for (MasterChangeErrorCode code : MasterChangeErrorCode.values()) {
            assertThat(readme).as("backend/README.md 应当登记 " + code.code()).contains(String.valueOf(code.code()));
        }
    }
}
