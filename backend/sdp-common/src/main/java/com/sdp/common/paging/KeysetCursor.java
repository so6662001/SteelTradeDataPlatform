package com.sdp.common.paging;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * 键集分页的游标：上一页最后一行的排序列的值，编码成一个不透明的字符串交给调用方，取下一页时原样传回。
 *
 * <p>游标里只有排序列的值，没有企业标识。企业标识永远从登录身份里取、单独拼进查询条件，
 * 所以调用方改游标最多只能改变“从自己数据的哪里开始翻”，看不到别的企业的数据。
 * 排序列不要选敏感的列（价格、金额）。
 *
 * <p>支持的值：Long、Integer、String、LocalDate、LocalDateTime、BigDecimal。
 */
public final class KeysetCursor {

    /** 游标最长多少个字符，超过的直接拒绝。 */
    private static final int MAX_LENGTH = 1024;
    private static final char SEPARATOR = '\u0001';

    private KeysetCursor() {
    }

    /** 把最后一行的排序列的值编码成游标。 */
    public static String encode(List<?> values) {
        if (values.isEmpty()) {
            throw new IllegalArgumentException("游标至少要有一个值");
        }
        StringBuilder text = new StringBuilder();
        for (Object value : values) {
            if (text.length() > 0) {
                text.append(SEPARATOR);
            }
            text.append(tag(value)).append(value);
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.toString().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 解码调用方传回来的游标。
     *
     * @param cursor 游标
     * @param types  各排序列的类型，顺序和编码时一致
     * @return 各排序列的值，可以直接当查询参数
     * @throws BizException 游标不是合法的（被改过、不是这个接口的游标），按参数格式错误处理
     */
    public static List<Object> decode(String cursor, Class<?>... types) {
        try {
            if (cursor == null || cursor.isEmpty() || cursor.length() > MAX_LENGTH) {
                throw new IllegalArgumentException("长度不对");
            }
            String text = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            String[] parts = text.split(String.valueOf(SEPARATOR), -1);
            if (parts.length != types.length) {
                throw new IllegalArgumentException("值的个数不对");
            }
            List<Object> values = new ArrayList<>(parts.length);
            for (int i = 0; i < parts.length; i++) {
                values.add(parse(parts[i], types[i]));
            }
            return values;
        } catch (RuntimeException e) {
            // 提示里不带游标的内容
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "分页游标无效", e);
        }
    }

    private static char tag(Object value) {
        if (value instanceof Long || value instanceof Integer) {
            return 'L';
        }
        if (value instanceof String text) {
            if (text.indexOf(SEPARATOR) >= 0) {
                throw new IllegalArgumentException("排序列的值里不能有控制字符");
            }
            return 'S';
        }
        if (value instanceof LocalDate) {
            return 'D';
        }
        if (value instanceof LocalDateTime) {
            return 'T';
        }
        if (value instanceof BigDecimal) {
            return 'N';
        }
        throw new IllegalArgumentException("游标不支持这种类型：" + (value == null ? "null" : value.getClass().getName()));
    }

    private static Object parse(String part, Class<?> type) {
        if (part.isEmpty()) {
            throw new IllegalArgumentException("空值");
        }
        char tag = part.charAt(0);
        String body = part.substring(1);
        if (type == Long.class && tag == 'L') {
            return Long.valueOf(body);
        }
        if (type == Integer.class && tag == 'L') {
            return Integer.valueOf(body);
        }
        if (type == String.class && tag == 'S') {
            return body;
        }
        if (type == LocalDate.class && tag == 'D') {
            return LocalDate.parse(body);
        }
        if (type == LocalDateTime.class && tag == 'T') {
            return LocalDateTime.parse(body);
        }
        if (type == BigDecimal.class && tag == 'N') {
            return new BigDecimal(body);
        }
        throw new IllegalArgumentException("类型不对");
    }
}
