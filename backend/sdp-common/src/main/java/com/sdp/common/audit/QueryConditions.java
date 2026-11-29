package com.sdp.common.audit;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一次查询的条件：查哪个视图、哪些指标、按哪些维度、什么粒度、哪段日期、筛选了什么。
 *
 * <p>全部是编码和日期，没有放结果的地方，也没有放任意文字说明的地方。
 * 每个编码最长 {@value #MAX_CODE_LENGTH} 个字符，写成 JSON 后最长 {@value #MAX_JSON_LENGTH} 个字符，
 * 超过的在 {@link Builder#build()} 时报错：条件大到记不下来的查询不该放行。
 */
public final class QueryConditions {

    public static final int MAX_CODE_LENGTH = 64;
    public static final int MAX_JSON_LENGTH = 16000;

    private final String viewCode;
    private final List<String> metrics;
    private final List<String> dimensions;
    private final String granularity;
    private final LocalDate dateFrom;
    private final LocalDate dateTo;
    private final Map<String, List<String>> filters;
    private final String json;

    private QueryConditions(Builder builder) {
        this.viewCode = code("视图", builder.viewCode);
        this.metrics = codes("指标", builder.metrics);
        this.dimensions = codes("维度", builder.dimensions);
        this.granularity = code("粒度", builder.granularity);
        this.dateFrom = builder.dateFrom;
        this.dateTo = builder.dateTo;
        Map<String, List<String>> copy = new LinkedHashMap<>();
        builder.filters.forEach((name, values) -> copy.put(code("筛选项", name), codes("筛选值", values)));
        this.filters = Collections.unmodifiableMap(copy);
        this.json = writeJson();
        if (json.length() > MAX_JSON_LENGTH) {
            throw new IllegalArgumentException("查询条件太长，记不进查询审计");
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public String viewCode() {
        return viewCode;
    }

    public List<String> metrics() {
        return metrics;
    }

    public List<String> dimensions() {
        return dimensions;
    }

    public String granularity() {
        return granularity;
    }

    public LocalDate dateFrom() {
        return dateFrom;
    }

    public LocalDate dateTo() {
        return dateTo;
    }

    public Map<String, List<String>> filters() {
        return filters;
    }

    /** 写成 JSON，各项的顺序固定。 */
    public String toJson() {
        return json;
    }

    private String writeJson() {
        StringBuilder out = new StringBuilder(256).append('{');
        AuditText.quote(out, "view").append(':');
        AuditText.quote(out, viewCode).append(',');
        AuditText.quote(out, "metrics").append(':');
        array(out, metrics).append(',');
        AuditText.quote(out, "dimensions").append(':');
        array(out, dimensions).append(',');
        AuditText.quote(out, "granularity").append(':');
        AuditText.quote(out, granularity).append(',');
        AuditText.quote(out, "dateFrom").append(':');
        AuditText.quote(out, dateFrom == null ? "" : dateFrom.toString()).append(',');
        AuditText.quote(out, "dateTo").append(':');
        AuditText.quote(out, dateTo == null ? "" : dateTo.toString()).append(',');
        AuditText.quote(out, "filters").append(":{");
        Iterator<Map.Entry<String, List<String>>> iterator = filters.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, List<String>> filter = iterator.next();
            AuditText.quote(out, filter.getKey()).append(':');
            array(out, filter.getValue());
            if (iterator.hasNext()) {
                out.append(',');
            }
        }
        return out.append("}}").toString();
    }

    private static StringBuilder array(StringBuilder out, List<String> values) {
        out.append('[');
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            AuditText.quote(out, values.get(i));
        }
        return out.append(']');
    }

    private static String code(String what, String value) {
        String code = value == null ? "" : value.strip();
        if (code.length() > MAX_CODE_LENGTH) {
            throw new IllegalArgumentException(what + "的编码最长 " + MAX_CODE_LENGTH + " 个字符");
        }
        return code;
    }

    private static List<String> codes(String what, Collection<String> values) {
        List<String> copy = new ArrayList<>(values.size());
        for (String value : values) {
            copy.add(code(what, value));
        }
        return Collections.unmodifiableList(copy);
    }

    public static final class Builder {

        private String viewCode;
        private List<String> metrics = List.of();
        private List<String> dimensions = List.of();
        private String granularity;
        private LocalDate dateFrom;
        private LocalDate dateTo;
        private final Map<String, List<String>> filters = new LinkedHashMap<>();

        private Builder() {
        }

        /** 查的是哪个视图或看板组件，编码。 */
        public Builder view(String viewCode) {
            this.viewCode = viewCode;
            return this;
        }

        /** 指标的编码。 */
        public Builder metrics(Collection<String> metricCodes) {
            this.metrics = List.copyOf(metricCodes);
            return this;
        }

        /** 维度的编码。 */
        public Builder dimensions(Collection<String> dimensionCodes) {
            this.dimensions = List.copyOf(dimensionCodes);
            return this;
        }

        /** 时间粒度的编码。 */
        public Builder granularity(String granularity) {
            this.granularity = granularity;
            return this;
        }

        public Builder dateRange(LocalDate from, LocalDate to) {
            this.dateFrom = from;
            this.dateTo = to;
            return this;
        }

        /** 一个筛选项：维度的编码，和选中的取值的编码。 */
        public Builder filter(String dimensionCode, Collection<String> valueCodes) {
            if (dimensionCode == null || dimensionCode.isBlank()) {
                throw new IllegalArgumentException("筛选项的编码不能为空");
            }
            this.filters.put(dimensionCode, List.copyOf(valueCodes));
            return this;
        }

        public QueryConditions build() {
            return new QueryConditions(this);
        }
    }
}
