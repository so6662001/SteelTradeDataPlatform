package com.sdp.masterdata.change;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 变更单里的一个操作。
 *
 * @param kind 种类
 * @param body 字段，名字和对应的模块改动记录一样（见 {@link ChangeOpKind}）。两处可以不给标识而给编码，
 *             给同一张单里新增的大类用：新增品名的 {@code categoryCode}（代替 categoryId）、
 *             品名改归的 {@code targetCategoryCode}（代替 targetCategoryId）
 */
public record ChangeOp(ChangeOpKind kind, Map<String, Object> body) {

    public static final String CATEGORY_CODE = "categoryCode";
    public static final String TARGET_CATEGORY_CODE = "targetCategoryCode";

    public ChangeOp {
        if (kind == null) {
            throw new IllegalArgumentException("操作要写明种类");
        }
        body = body == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(body));
    }

    /** 取一个字段当整数标识；没有或者不是数的返回 null。 */
    public Long longOf(String field) {
        Object value = body.get(field);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && text.matches("[0-9]{1,18}")) {
            return Long.parseLong(text);
        }
        return null;
    }

    public String textOf(String field) {
        Object value = body.get(field);
        return value == null ? null : String.valueOf(value);
    }
}
