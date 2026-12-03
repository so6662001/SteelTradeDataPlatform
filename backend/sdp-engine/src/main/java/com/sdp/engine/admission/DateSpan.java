package com.sdp.engine.admission;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 一段连续的业务日期，两头都含。
 */
public record DateSpan(LocalDate from, LocalDate to) {

    public DateSpan {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("起点不能晚于终点");
        }
    }

    public boolean contains(LocalDate date) {
        return !date.isBefore(from) && !date.isAfter(to);
    }
}
