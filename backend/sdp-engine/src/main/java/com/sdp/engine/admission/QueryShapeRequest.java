package com.sdp.engine.admission;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 调用方原样交进来的查询形态，还没有校验过。维度一律用编码（字符串）：认不认识、允不允许由准入组件判断，
 * 调用方不要自己先筛一遍。企业、可见范围不在这里面，从 {@link QuerySubject} 来。
 *
 * @param exit      出口
 * @param rows      行维度的编码，见 {@link QueryDim}
 * @param cols      列维度的编码
 * @param filters   筛选条件
 * @param from      时间范围的起点（业务日期，含）
 * @param to        时间范围的终点（业务日期，含）
 * @param timeGrain 按时间展开时的时间粒度，见 {@link QueryTimeGrain}；行、列里没有时间维度时为 null
 */
public record QueryShapeRequest(QueryExit exit, List<String> rows, List<String> cols, List<Filter> filters,
                                LocalDate from, LocalDate to, String timeGrain) {

    public QueryShapeRequest {
        rows = copy(rows);
        cols = copy(cols);
        filters = copy(filters);
    }

    /** 原样留着空元素：请求里写了什么由解析的那一步判断，不在这里抛空指针。 */
    private static <T> List<T> copy(List<T> values) {
        return values == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(values));
    }

    /**
     * 一项筛选条件。
     *
     * @param dim     维度的编码
     * @param mode    筛选的方式；只接受 {@link #INCLUDE}（层级选择和多选包含，PV-21），为 null 时按它算
     * @param members 选中的成员：大类是大类编码，品名是品名标识，别的维度是各自的成员编码
     */
    public record Filter(String dim, String mode, List<String> members) {

        /** 多选包含。 */
        public static final String INCLUDE = "INCLUDE";

        public Filter {
            members = copy(members);
        }

        public static Filter include(String dim, String... members) {
            return new Filter(dim, INCLUDE, Arrays.asList(members));
        }
    }
}
