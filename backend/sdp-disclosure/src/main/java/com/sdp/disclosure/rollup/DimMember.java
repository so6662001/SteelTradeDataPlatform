package com.sdp.disclosure.rollup;

import java.util.Objects;

/**
 * 一个维度上的一个成员：一个规格、一个壁厚取值、一个规格段。
 *
 * @param key    成员的标识（主数据里的标识或编码），同一个维度、同一个粒度上不重复
 * @param sortNo 主数据的排序号，用作数值相同时的固定顺序
 */
public record DimMember(String key, long sortNo) {

    public DimMember {
        Objects.requireNonNull(key, "成员的标识不能为空");
        if (key.isBlank()) {
            throw new IllegalArgumentException("成员的标识不能是空白");
        }
    }

    public static DimMember of(String key, long sortNo) {
        return new DimMember(key, sortNo);
    }
}
