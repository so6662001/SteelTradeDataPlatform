package com.sdp.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class CommonErrorCodeTest {

    @Test
    void 编号不重复() {
        Map<Integer, Long> counts = Arrays.stream(CommonErrorCode.values())
                .collect(Collectors.groupingBy(CommonErrorCode::code, Collectors.counting()));
        assertThat(counts.values()).allMatch(count -> count == 1);
    }

    @Test
    void 编号落在PRD规定的分段里() {
        assertThat(CommonErrorCode.SUCCESS.category()).isEqualTo(ErrorCategory.SUCCESS);
        assertThat(CommonErrorCode.UNAUTHENTICATED.category()).isEqualTo(ErrorCategory.AUTH);
        assertThat(CommonErrorCode.FORBIDDEN.category()).isEqualTo(ErrorCategory.AUTH);
        assertThat(CommonErrorCode.REQUIRED_FIELD_MISSING.category()).isEqualTo(ErrorCategory.REQUEST_FORMAT);
        assertThat(CommonErrorCode.RESOURCE_NOT_FOUND.category()).isEqualTo(ErrorCategory.BUSINESS_STATE);
        assertThat(CommonErrorCode.TOO_MANY_REQUESTS.category()).isEqualTo(ErrorCategory.RATE_LIMIT);
        assertThat(CommonErrorCode.INTERNAL_ERROR.category()).isEqualTo(ErrorCategory.INTERNAL);
        for (CommonErrorCode code : CommonErrorCode.values()) {
            assertThat(code.category()).as(code.name()).isNotNull();
        }
        assertThatThrownBy(() -> ErrorCategory.of(6000)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ErrorCategory.of(999)).isInstanceOf(IllegalArgumentException.class);
    }

    /** 原型“接口文档”页（docs/prototype/downstream/api-docs.html）列出的错误码，编号、HTTP 状态、含义要一致。 */
    @Test
    void 与原型接口文档页列出的错误码一致() {
        assertPrototype(CommonErrorCode.REQUIRED_FIELD_MISSING, 2002, 400, "必填字段缺失");
        assertPrototype(CommonErrorCode.INVALID_FIELD_FORMAT, 2003, 400, "字段类型或格式错误");
        assertPrototype(CommonErrorCode.MALFORMED_JSON, 2004, 400, "请求体不是合法的 JSON");
        assertPrototype(CommonErrorCode.TOO_MANY_REQUESTS, 4001, 429, "调用过于频繁");
        assertPrototype(CommonErrorCode.INTERNAL_ERROR, 5001, 500, "平台内部错误");
        assertPrototype(CommonErrorCode.SERVICE_UNAVAILABLE, 5002, 503, "服务暂不可用");
    }

    /** 原型里开放接口已经占用的编号，页面接口的错误码不能撞上。 */
    @Test
    void 页面接口的错误码不占用原型里开放接口的编号() {
        int[] openApiOnly = {1001, 1002, 1003, 1004, 1005, 2001, 2005, 3001, 3002, 3003, 3004, 3005, 3006, 3007, 3008};
        for (int reserved : openApiOnly) {
            assertThat(Arrays.stream(CommonErrorCode.values()).map(CommonErrorCode::code))
                    .as("编号 %s 留给开放接口", reserved).doesNotContain(reserved);
        }
    }

    private static void assertPrototype(CommonErrorCode code, int number, int httpStatus, String message) {
        assertThat(code.code()).isEqualTo(number);
        assertThat(code.httpStatus()).isEqualTo(httpStatus);
        assertThat(code.message()).isEqualTo(message);
    }
}
