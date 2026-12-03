package com.sdp.engine.admission;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * 一个大类在查询的时间范围里，哪些日期可以出数（PRD 08 第 1.1 节第 5 步）：品类有效池不少于 N_min 的日期才可以，
 * 不足的日期这个大类不返回数据，别的大类不受影响。
 *
 * @param categoryCode 大类编码
 * @param segments     把查询的时间范围不重不漏地分成的各段，从早到晚
 */
public record CategoryAvailability(String categoryCode, List<Segment> segments) {

    public CategoryAvailability {
        Objects.requireNonNull(categoryCode, "categoryCode");
        segments = List.copyOf(segments);
    }

    /** 这一天这个大类能不能出数。范围以外的日期一律不能。 */
    public boolean availableOn(LocalDate date) {
        for (Segment segment : segments) {
            if (segment.span().contains(date)) {
                return segment.available();
            }
        }
        return false;
    }

    /** 整个范围里每一天都能出数。 */
    public boolean availableThroughout() {
        return !segments.isEmpty() && segments.stream().allMatch(Segment::available);
    }

    /** 整个范围里没有一天能出数。 */
    public boolean unavailableThroughout() {
        return segments.stream().noneMatch(Segment::available);
    }

    /** 能出数的日期段，从早到晚。 */
    public List<DateSpan> availableSpans() {
        return segments.stream().filter(Segment::available).map(Segment::span).toList();
    }

    /**
     * 一段日期。
     *
     * @param span      业务日期段
     * @param available 品类有效池够不够 N_min；家数不知道的是 false
     * @param shortfall 还差几家，可以告诉厂家（池里有几家是厂家自己选的，不是下游的数据）；够的时候是 0；
     *                  家数不知道的时候是 null
     */
    public record Segment(DateSpan span, boolean available, Integer shortfall) {

        public Segment {
            Objects.requireNonNull(span, "span");
            if (available && (shortfall == null || shortfall != 0)) {
                throw new IllegalArgumentException("够的时候差 0 家");
            }
            if (!available && shortfall != null && shortfall <= 0) {
                throw new IllegalArgumentException("不够的时候至少差 1 家，或者不知道差几家");
            }
        }

        /** 家数知道不知道。 */
        public boolean known() {
            return shortfall != null;
        }
    }
}
