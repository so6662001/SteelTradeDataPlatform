package com.sdp.common.audit;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 变更前、变更后的值：一组“名字到文字”。
 *
 * <p>审计库的保留期长、能看的人和业务库不一样，所以这里收得很紧：
 * <ul>
 *   <li>名字像密钥、口令、令牌的，值一律换成 {@link #MASKED}，任何入口都一样。密钥只能用 {@link Builder#keyRef} 记编号；</li>
 *   <li>名字像价格、金额、数量、重量、销量、库存、客户的，值换成 {@link #MASKED}；看上去是带小数的数字的值也换掉。
 *       审计里只留“这一项变过”，不留变成了多少；</li>
 *   <li>平台自己定的参数（披露门槛、奖励规则、闸口状态这些，不是任何一家企业的经营数据）用 {@link Builder#platformParam}，
 *       照原样记，只有密钥类的名字仍然屏蔽；</li>
 *   <li>没有接收小数、任意对象的方法：金额、数量这些值没有地方放。</li>
 * </ul>
 * 每个值最长 {@value #MAX_VALUE_LENGTH} 个字符，超出的截断；最多 {@value #MAX_ENTRIES} 项，多出来的只记个数。
 */
public final class AuditValues {

    /** 被屏蔽的值在审计里的样子。 */
    public static final String MASKED = "[已屏蔽]";

    public static final int MAX_ENTRIES = 40;
    public static final int MAX_NAME_LENGTH = 64;
    public static final int MAX_VALUE_LENGTH = 200;
    /** 密钥编号的最大长度。比常见的密钥短，免得把密钥本身当编号记进来。 */
    public static final int MAX_KEY_REF_LENGTH = 32;

    static final String OVERFLOW_NAME = "…";

    private static final AuditValues NONE = new AuditValues(Map.of());

    private static final List<String> SECRET_WORDS = List.of(
            "secret", "password", "passwd", "pwd", "token", "credential", "privatekey", "apikey", "accesskey",
            "密钥", "口令", "密码", "令牌", "私钥");

    private static final List<String> BUSINESS_WORDS = List.of(
            "price", "amount", "money", "qty", "quantity", "weight", "tonnage", "sales", "stock", "inventory",
            "customer", "价", "金额", "数量", "重量", "吨", "销量", "库存", "客户", "余额", "货款");

    private static final Pattern DECIMAL_NUMBER = Pattern.compile("[-+]?[0-9][0-9,]*\\.[0-9]+%?");
    private static final Pattern KEY_REF = Pattern.compile("[A-Za-z0-9._:…-]{1," + MAX_KEY_REF_LENGTH + "}");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Map<String, String> entries;

    private AuditValues(Map<String, String> entries) {
        this.entries = entries;
    }

    /** 没有前后值。 */
    public static AuditValues none() {
        return NONE;
    }

    public static Builder builder() {
        return new Builder();
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /** 各项的名字和已经处理过的值，顺序是放进来的顺序。 */
    public Map<String, String> asMap() {
        return entries;
    }

    /** 写成 JSON 对象；没有内容时返回 null（审计库里那一列留空）。 */
    public String toJson() {
        return entries.isEmpty() ? null : AuditText.toJson(entries);
    }

    /** 只说有几项，不带内容：免得随手打日志把值带出去。 */
    @Override
    public String toString() {
        return "AuditValues[" + entries.size() + " 项]";
    }

    static boolean isSecretName(String name) {
        return containsAny(name, SECRET_WORDS);
    }

    static boolean isBusinessSensitiveName(String name) {
        return containsAny(name, BUSINESS_WORDS);
    }

    private static boolean containsAny(String name, List<String> words) {
        String normalized = name.toLowerCase(Locale.ROOT).replaceAll("[\\s_\\-.]", "");
        for (String word : words) {
            if (normalized.contains(word)) {
                return true;
            }
        }
        return false;
    }

    public static final class Builder {

        private final Map<String, String> entries = new LinkedHashMap<>();
        private int dropped;

        private Builder() {
        }

        /** 一段文字：状态、编码、名称这些。名字或值像敏感内容的会被屏蔽，见类说明。 */
        public Builder put(String name, String value) {
            return add(name, value, true);
        }

        /** 整数：版本号、个数、标识这些。名字像敏感内容的会被屏蔽。 */
        public Builder put(String name, long value) {
            return add(name, Long.toString(value), true);
        }

        public Builder put(String name, boolean value) {
            return add(name, value ? "是" : "否", true);
        }

        public Builder put(String name, Enum<?> value) {
            return add(name, value == null ? null : value.name(), true);
        }

        public Builder put(String name, LocalDate value) {
            return add(name, value == null ? null : value.toString(), true);
        }

        public Builder put(String name, LocalDateTime value) {
            return add(name, value == null ? null : DATE_TIME.format(value), true);
        }

        /** 一组编码，例如角色编码、权限点、可见的区域。 */
        public Builder putCodes(String name, Collection<String> codes) {
            return add(name, codes == null ? null : String.join(",", codes), true);
        }

        /**
         * 密钥的编号。只能放编号，不能放密钥本身：最长 {@value #MAX_KEY_REF_LENGTH} 个字符，
         * 只能有字母、数字和 . _ : - …，不合这个样子的按屏蔽处理。
         */
        public Builder keyRef(String name, String keyId) {
            String value = keyId == null ? null : keyId.strip();
            if (value != null && !KEY_REF.matcher(value).matches()) {
                value = MASKED;
            }
            return store(name, value);
        }

        /**
         * 平台自己定的参数或配置的值：披露门槛、奖励规则、闸口状态这些，照原样记。
         * 任何一家企业的经营数据（价格、金额、数量、客户）不许走这个入口。名字像密钥的仍然屏蔽。
         */
        public Builder platformParam(String name, String value) {
            return add(name, value, false);
        }

        public AuditValues build() {
            if (entries.isEmpty()) {
                return NONE;
            }
            Map<String, String> copy = new LinkedHashMap<>(entries);
            if (dropped > 0) {
                copy.put(OVERFLOW_NAME, "其余 " + dropped + " 项没有记录");
            }
            return new AuditValues(Collections.unmodifiableMap(copy));
        }

        private Builder add(String name, String value, boolean maskBusinessValues) {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("前后值的名字不能为空");
            }
            String stored = value;
            if (value != null) {
                boolean masked = isSecretName(name)
                        || (maskBusinessValues
                                && (isBusinessSensitiveName(name) || DECIMAL_NUMBER.matcher(value.strip()).matches()));
                if (masked) {
                    stored = MASKED;
                }
            }
            return store(name, stored);
        }

        private Builder store(String name, String value) {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("前后值的名字不能为空");
            }
            String key = AuditText.limit(name, MAX_NAME_LENGTH);
            if (!entries.containsKey(key) && entries.size() >= MAX_ENTRIES) {
                dropped++;
                return this;
            }
            entries.put(key, value == null ? "（空）" : AuditText.limit(value, MAX_VALUE_LENGTH));
            return this;
        }
    }
}
