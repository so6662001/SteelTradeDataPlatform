package com.sdp.engine.admission.rule;

import static com.sdp.engine.admission.rule.RuleAssert.accepted;
import static com.sdp.engine.admission.rule.RuleAssert.context;
import static com.sdp.engine.admission.rule.RuleAssert.rejected;
import static com.sdp.engine.admission.rule.RuleAssert.widest;

import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.Shapes;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * PV-133 第 3 点（V0.13，推断 N-89）：当期未结束的周期不接受，范围最晚到上一个已经结束的整周期。
 */
class UnfinishedPeriodRuleTest {

    private static final QueryRejectReason REASON = QueryRejectReason.PERIOD_NOT_FINISHED;

    private final UnfinishedPeriodRule rule = new UnfinishedPeriodRule();

    private static Shapes bySpec(String from, String to) {
        return Shapes.query().rows("SPEC").filter("PRODUCT", "700101").range(from, to);
    }

    @ParameterizedTest(name = "今天 {0}，范围到 {1}：{2}")
    @CsvSource({
            // 今天在 12 月上旬里：上旬没有结束
            "2026-12-03, 2026-12-10, false",
            // 上一个已经结束的整周期是 11 月下旬
            "2026-12-03, 2026-11-30, true",
            "2026-12-03, 2026-11-20, true",
            // 12 月整月、第四季度、全年都没有结束
            "2026-12-03, 2026-12-31, false",
            // 周期的最后一天当天还不算结束
            "2026-12-10, 2026-12-10, false",
            // 过了一天就算
            "2026-12-11, 2026-12-10, true",
            // 终点在将来
            "2026-12-03, 2027-01-10, false",
    })
    void rangeMustEndBeforeToday(LocalDate today, String to, boolean ok) {
        Shapes shapes = bySpec("2026-11-01", to);
        ShapeContext context = context(today, widest());
        if (ok) {
            accepted(rule, shapes, context);
        } else {
            rejected(rule, shapes, context, REASON);
        }
    }

    @Test
    void appliesWhenASubProductDimensionIsOnlyAFilter() {
        rejected(rule, Shapes.query().rows("TIME").grain("MONTH").filter("MATERIAL", "HRB400E")
                .range("2026-12-01", "2026-12-31"), context(widest()), REASON);
    }

    @Test
    void productLevelAndAboveMayReachToday() {
        accepted(rule, Shapes.query().rows("PRODUCT").range("2026-12-01", "2026-12-03"), context(widest()));
        accepted(rule, Shapes.query().rows("CATEGORY").range("2026-12-01", "2026-12-31"), context(widest()));
    }
}
