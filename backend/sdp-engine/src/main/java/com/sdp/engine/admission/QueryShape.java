package com.sdp.engine.admission;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 认得出来的查询形态：维度都在 {@link QueryDim} 里，筛选都是多选包含。由 {@link QueryShapeParser} 从请求解析出来。
 * 到这一步只说明“写法认识”，能不能出数还要过各条规则。
 *
 * @param exit      出口
 * @param rows      行维度
 * @param cols      列维度
 * @param filters   筛选条件：维度 → 选中的成员（去掉了重复的，顺序照请求）
 * @param from      时间范围的起点（含）
 * @param to        时间范围的终点（含）
 * @param timeGrain 按时间展开的粒度；行、列里没有时间维度时为 null
 */
public record QueryShape(QueryExit exit, List<QueryDim> rows, List<QueryDim> cols, Map<QueryDim, List<String>> filters,
                         LocalDate from, LocalDate to, QueryTimeGrain timeGrain) {

    public QueryShape {
        rows = List.copyOf(rows);
        cols = List.copyOf(cols);
        Map<QueryDim, List<String>> copy = new EnumMap<>(QueryDim.class);
        filters.forEach((dim, members) -> copy.put(dim, List.copyOf(members)));
        filters = Collections.unmodifiableMap(copy);
    }

    /** 行、列里的全部维度。 */
    public List<QueryDim> axes() {
        List<QueryDim> all = new ArrayList<>(rows);
        all.addAll(cols);
        return all;
    }

    /** 用到的全部维度：作行、列的，和设了筛选条件的。“用到”不区分这两种用法，规则对它们一样对待。 */
    public Set<QueryDim> used() {
        Set<QueryDim> used = EnumSet.noneOf(QueryDim.class);
        used.addAll(rows);
        used.addAll(cols);
        used.addAll(filters.keySet());
        return used;
    }

    /** 用到的品名以下的维度（作行、列或者设了条件，PV-133）。 */
    public Set<QueryDim> subProductDims() {
        Set<QueryDim> dims = EnumSet.noneOf(QueryDim.class);
        for (QueryDim dim : used()) {
            if (dim.subProduct()) {
                dims.add(dim);
            }
        }
        return dims;
    }

    /** 用到了品名以下的层级。 */
    public boolean usesSubProduct() {
        return !subProductDims().isEmpty();
    }

    /** 用到了品名一级：按品名作行、列，或者选了品名。 */
    public boolean usesProduct() {
        return used().contains(QueryDim.PRODUCT);
    }

    /** 用到的全国以外的地区层级（作行、列或者设了条件）。 */
    public Set<QueryDim> subNationalRegions() {
        Set<QueryDim> dims = EnumSet.noneOf(QueryDim.class);
        for (QueryDim dim : used()) {
            if (dim.subNational()) {
                dims.add(dim);
            }
        }
        return dims;
    }

    /** 按时间展开。 */
    public boolean byTime() {
        return timeGrain != null;
    }

    /** 某个维度选中的成员；没有设条件时是空的。 */
    public List<String> members(QueryDim dim) {
        return filters.getOrDefault(dim, List.of());
    }
}
