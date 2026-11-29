package com.sdp.common.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCategory;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AuthErrorCodeTest {

    @Test
    void 编号都在x3xx子段() {
        for (AuthErrorCode code : AuthErrorCode.values()) {
            assertThat(code.code() % 1000).as(code.name()).isBetween(300, 399);
            assertThat(code.category()).as(code.name()).isNotNull();
        }
        assertThat(AuthErrorCode.CROSS_SITE_REQUEST.code()).isEqualTo(1301);
        assertThat(AuthErrorCode.CROSS_SITE_REQUEST.httpStatus()).isEqualTo(403);
        assertThat(AuthErrorCode.CROSS_SITE_REQUEST.category()).isEqualTo(ErrorCategory.AUTH);
    }

    @Test
    void 不和公共错误码_原型里开放接口的编号撞号_自己也不重复() {
        Set<Integer> taken = new HashSet<>();
        Arrays.stream(CommonErrorCode.values()).forEach(code -> taken.add(code.code()));
        taken.addAll(Set.of(1001, 1002, 1003, 1004, 1005, 2001, 2005, 3001, 3002, 3003, 3004, 3005, 3006, 3007,
                3008));
        Set<Integer> own = new HashSet<>();
        for (AuthErrorCode code : AuthErrorCode.values()) {
            assertThat(taken).as(code.name()).doesNotContain(code.code());
            assertThat(own.add(code.code())).as("编号 %s 重复", code.code()).isTrue();
        }
    }

    /** backend/README.md 的登记表要和代码一样：每个错误码一行，编号、HTTP 状态、提示都对得上。 */
    @Test
    void 每个错误码都登记在后端README里() {
        String readme = RepoFiles.read("backend/README.md");
        for (AuthErrorCode code : AuthErrorCode.values()) {
            assertThat(readme).as("backend/README.md 里要登记 %s", code.name())
                    .contains("| " + code.code() + " | " + code.httpStatus() + " | " + code.message() + " |");
        }
        assertThat(readme).contains("x3xx");
    }
}
