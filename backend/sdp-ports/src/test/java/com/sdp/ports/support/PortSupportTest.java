package com.sdp.ports.support;

import static com.sdp.ports.support.PortAssertions.assertFailsWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.ports.PortErrorCode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * 各端口共用的小工具：参数校验、脱敏、回调报文、替身的幂等登记和故障注入。
 */
class PortSupportTest {

    @Test
    void 金额统一成两位小数_超过两位小数或为负的被拒绝() {
        assertThat(PortArgs.requirePositiveAmount(new BigDecimal("12"), "amount")).isEqualTo(new BigDecimal("12.00"));
        assertThat(PortArgs.requirePositiveAmount(new BigDecimal("12.5"), "amount"))
                .isEqualTo(new BigDecimal("12.50"));
        assertThat(PortArgs.requirePositiveAmount(new BigDecimal("12.500"), "amount"))
                .isEqualTo(new BigDecimal("12.50"));
        assertThat(PortArgs.requireNonNegativeAmount(BigDecimal.ZERO, "amount")).isEqualTo(new BigDecimal("0.00"));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT,
                () -> PortArgs.requirePositiveAmount(new BigDecimal("12.345"), "amount"));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT,
                () -> PortArgs.requirePositiveAmount(BigDecimal.ZERO, "amount"));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT,
                () -> PortArgs.requireNonNegativeAmount(new BigDecimal("-0.01"), "amount"));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> PortArgs.requirePositiveAmount(null, "amount"));
    }

    @Test
    void 幂等键只能是一到六十四位的字母数字和几个符号() {
        assertThat(PortArgs.requireIdempotencyKey("order-1:pay_2.retry")).isEqualTo("order-1:pay_2.retry");
        assertThat(PortArgs.requireIdempotencyKey("a".repeat(64))).hasSize(64);
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> PortArgs.requireIdempotencyKey("a".repeat(65)));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> PortArgs.requireIdempotencyKey("有中文"));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> PortArgs.requireIdempotencyKey("a b"));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> PortArgs.requireIdempotencyKey(""));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> PortArgs.requireIdempotencyKey(null));
    }

    @Test
    void 文字去掉首尾空白_太长的被拒绝() {
        assertThat(PortArgs.requireText("  订单标题 ", "subject")).isEqualTo("订单标题");
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT, () -> PortArgs.requireText("长".repeat(513), "subject"));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> PortArgs.requireText("   ", "subject"));
    }

    @Test
    void 校验失败的提示只带字段名_不带字段的值() {
        assertThatThrownBy(() -> PortArgs.requireMobile("13812345678x", "recipient.mobile"))
                .hasMessageContaining("recipient.mobile").hasMessageNotContaining("13812345678");
        assertThatThrownBy(() -> PortArgs.requireCreditCode("bad-code", "unifiedSocialCreditCode"))
                .hasMessageContaining("unifiedSocialCreditCode").hasMessageNotContaining("bad-code");
    }

    @Test
    void 时长必须大于零() {
        assertThat(PortArgs.requirePositiveDuration(Duration.ofSeconds(1), "validFor")).isEqualTo(Duration.ofSeconds(1));
        assertFailsWith(CommonErrorCode.INVALID_FIELD_FORMAT,
                () -> PortArgs.requirePositiveDuration(Duration.ofSeconds(-1), "validFor"));
    }

    @Test
    void 手机号只留前三后四_邮箱只留首字符和域名_凭据只留后四位() {
        assertThat(Masking.mobile("13812345678")).isEqualTo("138****5678");
        assertThat(Masking.mobile(null)).isEqualTo("***");
        assertThat(Masking.mobile("123")).isEqualTo("***");
        assertThat(Masking.email("buyer@example.com")).isEqualTo("b***@example.com");
        assertThat(Masking.email("no-at-sign")).isEqualTo("***");
        assertThat(Masking.email(null)).isEqualTo("***");
        assertThat(Masking.secret("tok-9f8e7d6c5b4a")).isEqualTo("***5b4a");
        assertThat(Masking.secret("abcd")).isEqualTo("***");
        assertThat(Masking.secret(null)).isEqualTo("***");
    }

    @Test
    void 摘要是标准的SHA256() {
        assertThat(Digests.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(Digests.sha256Hex("abc".getBytes(StandardCharsets.UTF_8))).isEqualTo(Digests.sha256Hex("abc"));
    }

    @Test
    void 回调通知的请求头不分大小写_内容不可被外面改动_文字描述不带内容() {
        byte[] body = "amount=100".getBytes(StandardCharsets.UTF_8);
        InboundNotification notification = new InboundNotification(Map.of("X-Signature", "abc"), body);
        body[0] = 'X';
        notification.body()[1] = 'Y';

        assertThat(notification.header("x-signature")).isEqualTo("abc");
        assertThat(notification.header("X-SIGNATURE")).isEqualTo("abc");
        assertThat(notification.header("missing")).isNull();
        assertThat(notification.bodyAsUtf8()).isEqualTo("amount=100");
        assertThat(notification.toString()).doesNotContain("amount").doesNotContain("abc");
        assertThat(new InboundNotification(null, null).body()).isEmpty();
    }

    @Test
    void 替身的回调报文_原样的验得过_改过的和别的种类的验不过() {
        StubCallbackCodec codec = new StubCallbackCodec("payment");
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("paymentId", "P-1");
        fields.put("status", "PAID");

        InboundNotification genuine = codec.encode(fields);

        assertThat(codec.decode(genuine)).containsEntry("paymentId", "P-1").containsEntry("status", "PAID");
        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED, () -> codec.decode(new InboundNotification(
                genuine.headers(), genuine.bodyAsUtf8().replace("PAID", "FAILED").getBytes(StandardCharsets.UTF_8))));
        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED,
                () -> codec.decode(new InboundNotification(Map.of(), genuine.body())));
        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED,
                () -> new StubCallbackCodec("payment").decode(genuine));
        assertFailsWith(PortErrorCode.CALLBACK_VERIFICATION_FAILED,
                () -> new StubCallbackCodec("invoice").decode(genuine));
        assertFailsWith(CommonErrorCode.REQUIRED_FIELD_MISSING, () -> codec.decode(null));
    }

    @Test
    void 幂等登记_同键同内容只执行一次_同键异内容报冲突_执行失败的不登记() {
        StubIdempotency idempotency = new StubIdempotency();
        AtomicInteger executed = new AtomicInteger();

        String first = idempotency.execute("k1", "内容甲", () -> "R-" + executed.incrementAndGet());
        String second = idempotency.execute("k1", "内容甲", () -> "R-" + executed.incrementAndGet());

        assertThat(first).isEqualTo("R-1");
        assertThat(second).isEqualTo("R-1");
        assertThat(executed).hasValue(1);
        assertFailsWith(PortErrorCode.IDEMPOTENCY_KEY_CONFLICT,
                () -> idempotency.execute("k1", "内容乙", () -> "R-" + executed.incrementAndGet()));
        assertThat(executed).hasValue(1);

        assertThatThrownBy(() -> idempotency.execute("k2", "内容甲", () -> {
            throw new IllegalStateException("执行失败");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(idempotency.contains("k2")).isFalse();
        assertThat(idempotency.execute("k2", "内容甲", () -> "R-ok")).isEqualTo("R-ok");

        idempotency.clear();
        assertThat(idempotency.contains("k1")).isFalse();
    }

    @Test
    void 故障注入_只影响指定的次数_可以清除() {
        StubFaults faults = new StubFaults();
        faults.check();

        faults.failNext(2, PortErrorCode.UPSTREAM_TIMEOUT);
        assertFailsWith(PortErrorCode.UPSTREAM_TIMEOUT, faults::check);
        assertFailsWith(PortErrorCode.UPSTREAM_TIMEOUT, faults::check);
        faults.check();

        faults.unavailableOnce();
        assertFailsWith(PortErrorCode.UPSTREAM_UNAVAILABLE, faults::check);
        faults.check();

        faults.timeoutOnce();
        faults.clear();
        faults.check();

        assertThatThrownBy(() -> faults.failNext(-1, PortErrorCode.UPSTREAM_TIMEOUT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> faults.failNext(1, null)).isInstanceOf(IllegalArgumentException.class);
    }
}
