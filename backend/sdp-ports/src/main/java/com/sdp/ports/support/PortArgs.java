package com.sdp.ports.support;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.regex.Pattern;

/**
 * 端口入参的校验。出错时只说是哪个字段，不回显字段的值（backend/README.md“出错时对外说什么”）。
 */
public final class PortArgs {

    /** 金额的小数位数：人民币，到分。 */
    public static final int AMOUNT_SCALE = 2;

    private static final int MAX_KEY_LENGTH = 64;
    private static final int MAX_TEXT_LENGTH = 512;
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9_.:\\-]{1,64}");
    private static final Pattern CREDIT_CODE = Pattern.compile("[0-9A-Z]{18}");
    private static final Pattern MOBILE = Pattern.compile("1[0-9]{10}");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}");
    private static final Pattern OBJECT_KEY_SEGMENT = Pattern.compile("[A-Za-z0-9_\\-][A-Za-z0-9._\\-]*");

    private PortArgs() {
    }

    public static <T> T requireNonNull(T value, String field) {
        if (value == null) {
            throw missing(field);
        }
        return value;
    }

    public static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw missing(field);
        }
        if (value.length() > MAX_TEXT_LENGTH) {
            throw invalid(field);
        }
        return value.trim();
    }

    /** 可以没有的文字：没有给或者全是空白的当作没有（null）；给了就去掉首尾空白，超过 maxLength 个字不收。 */
    public static String optionalText(String value, int maxLength, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.trim();
        if (text.length() > maxLength) {
            throw invalid(field);
        }
        return text;
    }

    /** 幂等键：1 到 64 位的字母、数字、下划线、点、冒号、连字符。由调用方生成，同一次业务操作重试时保持不变。 */
    public static String requireIdempotencyKey(String value) {
        if (value == null || value.isBlank()) {
            throw missing("idempotencyKey");
        }
        if (value.length() > MAX_KEY_LENGTH || !IDEMPOTENCY_KEY.matcher(value).matches()) {
            throw invalid("idempotencyKey");
        }
        return value;
    }

    public static long requirePositiveId(long value, String field) {
        if (value <= 0) {
            throw invalid(field);
        }
        return value;
    }

    /** 金额必须大于零、最多两位小数；返回统一成两位小数的值，方便比较。 */
    public static BigDecimal requirePositiveAmount(BigDecimal value, String field) {
        BigDecimal amount = requireNonNegativeAmount(value, field);
        if (amount.signum() <= 0) {
            throw invalid(field);
        }
        return amount;
    }

    public static BigDecimal requireNonNegativeAmount(BigDecimal value, String field) {
        if (value == null) {
            throw missing(field);
        }
        if (value.signum() < 0 || value.stripTrailingZeros().scale() > AMOUNT_SCALE) {
            throw invalid(field);
        }
        return value.setScale(AMOUNT_SCALE);
    }

    public static String requireCreditCode(String value, String field) {
        String text = requireText(value, field);
        if (!CREDIT_CODE.matcher(text).matches()) {
            throw invalid(field);
        }
        return text;
    }

    public static String requireMobile(String value, String field) {
        String text = requireText(value, field);
        if (!MOBILE.matcher(text).matches()) {
            throw invalid(field);
        }
        return text;
    }

    public static String requireEmail(String value, String field) {
        String text = requireText(value, field);
        if (!EMAIL.matcher(text).matches()) {
            throw invalid(field);
        }
        return text;
    }

    /**
     * 对象存储的键：用 / 分段，每段只能是字母、数字、点、下划线、连字符，不能以点开头（所以不可能有 . 和 ..）。
     * 这样替身把文件放本地目录时不会被带出根目录。
     */
    public static String requireObjectKey(String value, String field) {
        if (value == null || value.isBlank()) {
            throw missing(field);
        }
        if (value.length() > MAX_TEXT_LENGTH) {
            throw invalid(field);
        }
        for (String segment : value.split("/", -1)) {
            if (!OBJECT_KEY_SEGMENT.matcher(segment).matches()) {
                throw invalid(field);
            }
        }
        return value;
    }

    public static Duration requirePositiveDuration(Duration value, String field) {
        if (value == null) {
            throw missing(field);
        }
        if (value.isZero() || value.isNegative()) {
            throw invalid(field);
        }
        return value;
    }

    public static BizException missing(String field) {
        return new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING, "必填字段缺失：" + field);
    }

    public static BizException invalid(String field) {
        return new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "字段类型或格式错误：" + field);
    }
}
