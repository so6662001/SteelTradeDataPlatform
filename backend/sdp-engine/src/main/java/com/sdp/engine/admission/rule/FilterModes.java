package com.sdp.engine.admission.rule;

import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.QueryShapeRequest;
import java.util.Locale;
import java.util.Set;

/**
 * 筛选的方式（PV-21）：只有层级选择和多选包含。“排除某项”不提供——“全部 − 排除一项”可以差出一项；
 * 别的方式（范围、不等于、模糊匹配）也一律不认。
 */
public final class FilterModes {

    private static final Set<String> EXCLUDE = Set.of("EXCLUDE", "NOT_IN", "NOT", "NE", "NEQ", "NOT_EQUAL", "EXCEPT",
            "MINUS", "!=", "<>");

    private FilterModes() {
    }

    /** 不是多选包含就拒绝。没有写方式的按多选包含算。 */
    public static void check(String mode) {
        if (mode == null || QueryShapeRequest.Filter.INCLUDE.equals(mode)) {
            return;
        }
        if (EXCLUDE.contains(mode.trim().toUpperCase(Locale.ROOT))) {
            throw new QueryRejectedException(QueryRejectReason.EXCLUDE_FILTER);
        }
        throw new QueryRejectedException(QueryRejectReason.FILTER_MODE_UNSUPPORTED);
    }
}
