package com.sdp.engine.admission;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** 测试里拼查询请求用。默认：多维查询，2026 年 11 月整月，不按时间展开。 */
public final class Shapes {

    private QueryExit exit = QueryExit.MULTI_DIM_QUERY;
    private final List<String> rows = new ArrayList<>();
    private final List<String> cols = new ArrayList<>();
    private final List<QueryShapeRequest.Filter> filters = new ArrayList<>();
    private LocalDate from = LocalDate.of(2026, 11, 1);
    private LocalDate to = LocalDate.of(2026, 11, 30);
    private String timeGrain;

    private Shapes() {
    }

    public static Shapes query() {
        return new Shapes();
    }

    public Shapes exit(QueryExit value) {
        this.exit = value;
        return this;
    }

    public Shapes rows(String... dims) {
        rows.addAll(List.of(dims));
        return this;
    }

    public Shapes cols(String... dims) {
        cols.addAll(List.of(dims));
        return this;
    }

    public Shapes filter(String dim, String... members) {
        filters.add(QueryShapeRequest.Filter.include(dim, members));
        return this;
    }

    public Shapes filterMode(String dim, String mode, String... members) {
        filters.add(new QueryShapeRequest.Filter(dim, mode, List.of(members)));
        return this;
    }

    public Shapes range(String fromDate, String toDate) {
        this.from = fromDate == null ? null : LocalDate.parse(fromDate);
        this.to = toDate == null ? null : LocalDate.parse(toDate);
        return this;
    }

    public Shapes grain(String value) {
        this.timeGrain = value;
        return this;
    }

    public QueryShapeRequest request() {
        return new QueryShapeRequest(exit, rows, cols, filters, from, to, timeGrain);
    }

    public QueryShape shape() {
        return QueryShapeParser.parse(request());
    }
}
