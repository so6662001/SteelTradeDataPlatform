package com.sdp.disclosure.rollup;

import com.sdp.disclosure.CellContributions;
import java.util.Objects;

/**
 * 一组同父成员里的一个：一个规格、一个壁厚、品名一级的一个地区。
 *
 * @param key           成员的标识，同一组里不重复
 * @param sortNo        成员的固定顺序（主数据的排序号）：数值相同时先取它小的，再取标识小的，
 *                      保证每次算出来的划分相同（PV-87）。地区作成员时填行政区划代码的数值
 * @param contributions 这个成员在这个范围、这个度量上各企业的贡献；没有数据的给空的
 */
public record GroupMember(String key, long sortNo, CellContributions contributions) {

    public GroupMember {
        Objects.requireNonNull(key, "成员的标识不能为空");
        Objects.requireNonNull(contributions, "成员的贡献不能为空，没有数据用 CellContributions.empty");
        if (key.isBlank()) {
            throw new IllegalArgumentException("成员的标识不能是空白");
        }
    }
}
