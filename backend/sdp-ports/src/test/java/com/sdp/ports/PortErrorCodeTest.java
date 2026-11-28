package com.sdp.ports;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCategory;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class PortErrorCodeTest {

    /**
     * 已经被占用的编号：原型“接口文档”页（docs/prototype/downstream/api-docs.html）列出的开放接口错误码，
     * 和 backend/README.md 里登记的页面接口错误码。
     */
    private static final Set<Integer> TAKEN = Set.of(
            1001, 1002, 1003, 1004, 1005, 1101, 1102,
            2001, 2002, 2003, 2004, 2005, 2101, 2102, 2103,
            3001, 3002, 3003, 3004, 3005, 3006, 3007, 3008, 3101, 3102,
            4001, 5001, 5002);

    @Test
    void 编号不重复() {
        Map<Integer, Long> counts = Arrays.stream(PortErrorCode.values())
                .collect(Collectors.groupingBy(PortErrorCode::code, Collectors.counting()));

        assertThat(counts.values()).allMatch(count -> count == 1);
    }

    @Test
    void 编号落在PRD规定的分段里_并且都在x2xx子段() {
        for (PortErrorCode code : PortErrorCode.values()) {
            assertThat(code.category()).as(code.name())
                    .isIn(ErrorCategory.AUTH, ErrorCategory.BUSINESS_STATE, ErrorCategory.RATE_LIMIT,
                            ErrorCategory.INTERNAL);
            assertThat(code.code() % 1000).as(code.name() + " 应在 x2xx 子段").isBetween(200, 299);
        }
        assertThat(PortErrorCode.CALLBACK_VERIFICATION_FAILED.category()).isEqualTo(ErrorCategory.AUTH);
        assertThat(PortErrorCode.CAPABILITY_NOT_PROVIDED.category()).isEqualTo(ErrorCategory.BUSINESS_STATE);
        assertThat(PortErrorCode.TRANSFER_ALREADY_VERIFIED.category()).isEqualTo(ErrorCategory.BUSINESS_STATE);
        assertThat(PortErrorCode.NOTIFICATION_RATE_LIMITED.category()).isEqualTo(ErrorCategory.RATE_LIMIT);
        assertThat(PortErrorCode.UPSTREAM_UNAVAILABLE.category()).isEqualTo(ErrorCategory.INTERNAL);
        assertThat(PortErrorCode.UPSTREAM_TIMEOUT.category()).isEqualTo(ErrorCategory.INTERNAL);
    }

    @Test
    void 不占用原型接口文档页和公共错误码已经用掉的编号() {
        Set<Integer> common = Arrays.stream(CommonErrorCode.values()).map(CommonErrorCode::code)
                .collect(Collectors.toSet());

        for (PortErrorCode code : PortErrorCode.values()) {
            assertThat(TAKEN).as(code.name()).doesNotContain(code.code());
            assertThat(common).as(code.name()).doesNotContain(code.code());
        }
    }

    @Test
    void HTTP状态与分段相称_平台内部是5xx_其余是4xx() {
        for (PortErrorCode code : PortErrorCode.values()) {
            if (code.category() == ErrorCategory.INTERNAL) {
                assertThat(code.httpStatus()).as(code.name()).isBetween(500, 599);
            } else {
                assertThat(code.httpStatus()).as(code.name()).isBetween(400, 499);
            }
        }
        assertThat(PortErrorCode.NOTIFICATION_RATE_LIMITED.httpStatus()).isEqualTo(429);
        assertThat(PortErrorCode.CALLBACK_VERIFICATION_FAILED.httpStatus()).isEqualTo(401);
    }

    @Test
    void 对外的提示不为空_不带数字_不带内部细节() {
        for (PortErrorCode code : PortErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank()
                    .doesNotContainPattern("[0-9]")
                    .doesNotContain("货袋子").doesNotContain("替身").doesNotContain("Exception");
        }
    }

    @Test
    void 每个不允许的状态转换都有明确的错误码() {
        assertThat(PortErrorCode.ORDER_ALREADY_PAID.code()).isEqualTo(3212);
        assertThat(PortErrorCode.PAYMENT_STATE_NOT_ALLOWED.code()).isEqualTo(3214);
        assertThat(PortErrorCode.REFUND_NOT_ALLOWED.code()).isEqualTo(3215);
        assertThat(PortErrorCode.TRANSFER_ALREADY_VERIFIED.code()).isEqualTo(3222);
        assertThat(PortErrorCode.TRANSFER_STATE_NOT_ALLOWED.code()).isEqualTo(3226);
        assertThat(PortErrorCode.INVOICE_ALREADY_ISSUED.code()).isEqualTo(3232);
        assertThat(PortErrorCode.INVOICE_STATE_NOT_ALLOWED.code()).isEqualTo(3233);
        assertThat(PortErrorCode.SIGNING_ALREADY_SIGNED.code()).isEqualTo(3242);
        assertThat(PortErrorCode.SIGNING_STATE_NOT_ALLOWED.code()).isEqualTo(3243);
        assertThat(PortErrorCode.DELIVERY_STATE_NOT_ALLOWED.code()).isEqualTo(3255);
        assertThat(PortErrorCode.INVITE_EXPIRED.code()).isEqualTo(3272);
        assertThat(PortErrorCode.INVITE_REVOKED.code()).isEqualTo(3273);
        assertThat(PortErrorCode.INVITE_ALREADY_USED.code()).isEqualTo(3274);
    }
}
