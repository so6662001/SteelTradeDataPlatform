package com.sdp.engine.admission.rule;

import static com.sdp.engine.admission.rule.RuleAssert.accepted;
import static com.sdp.engine.admission.rule.RuleAssert.context;
import static com.sdp.engine.admission.rule.RuleAssert.granularity;
import static com.sdp.engine.admission.rule.RuleAssert.rejected;

import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.Shapes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * PV-133（V0.13 整周期校验，V0.14 材质一级也算品名以下）：用到品名以下的层级时，
 * 起点须是整周期首日、终点须是整周期末日；整周期指旬、月、季、年，不含周；取哪一级读该大类的配置。
 */
class WholePeriodRuleTest {

    private static final QueryRejectReason RANGE = QueryRejectReason.WHOLE_PERIOD_REQUIRED;
    private static final QueryRejectReason GRAIN = QueryRejectReason.WHOLE_PERIOD_TIME_GRAIN;

    private final WholePeriodRule rule = new WholePeriodRule();

    private static ShapeContext with(DisclosureWholePeriod period) {
        return context(granularity(DisclosureRegionGrain.CITY, DisclosureTimeGrain.DAY,
                DisclosureSpecLevel.SPEC_BAND, period));
    }

    private static Shapes bySpec() {
        return Shapes.query().rows("SPEC").filter("PRODUCT", "700101");
    }

    @ParameterizedTest(name = "整周期取 {0}：{1} 至 {2} 可以")
    @CsvSource({
            "TEN_DAY, 2026-11-01, 2026-11-10",
            "TEN_DAY, 2026-11-11, 2026-11-20",
            "TEN_DAY, 2026-11-21, 2026-11-30",
            "TEN_DAY, 2026-10-21, 2026-10-31",
            "TEN_DAY, 2026-02-21, 2026-02-28",
            "TEN_DAY, 2026-10-11, 2026-11-20",
            "TEN_DAY, 2026-11-01, 2026-11-30",
            "TEN_DAY, 2026-01-01, 2026-11-30",
            "MONTH,   2026-11-01, 2026-11-30",
            "MONTH,   2026-02-01, 2026-02-28",
            "MONTH,   2026-09-01, 2026-11-30",
            "QUARTER, 2026-07-01, 2026-09-30",
            "QUARTER, 2026-01-01, 2026-09-30",
            "YEAR,    2025-01-01, 2025-12-31",
            "YEAR,    2024-01-01, 2025-12-31",
    })
    void wholePeriodsAreAccepted(DisclosureWholePeriod period, String from, String to) {
        accepted(rule, bySpec().range(from, to), with(period));
    }

    @ParameterizedTest(name = "整周期取 {0}：{1} 至 {2} 拒绝")
    @CsvSource({
            // 起点不是周期首日
            "TEN_DAY, 2026-11-02, 2026-11-10",
            "TEN_DAY, 2026-11-10, 2026-11-20",
            "TEN_DAY, 2026-11-12, 2026-11-20",
            "TEN_DAY, 2026-11-22, 2026-11-30",
            // 终点不是周期末日
            "TEN_DAY, 2026-11-01, 2026-11-09",
            "TEN_DAY, 2026-11-01, 2026-11-11",
            "TEN_DAY, 2026-11-01, 2026-11-23",
            "TEN_DAY, 2026-11-21, 2026-11-29",
            "TEN_DAY, 2026-10-21, 2026-10-30",
            "TEN_DAY, 2026-02-21, 2026-02-27",
            // 任意一天
            "TEN_DAY, 2026-11-23, 2026-11-23",
            // 自然周：周一到周日
            "TEN_DAY, 2026-11-23, 2026-11-29",
            // 配的是月，整旬不够
            "MONTH,   2026-11-01, 2026-11-10",
            "MONTH,   2026-11-11, 2026-11-30",
            "MONTH,   2026-11-01, 2026-11-20",
            "MONTH,   2026-11-02, 2026-11-30",
            // 配的是季，整月不够
            "QUARTER, 2026-07-01, 2026-08-31",
            "QUARTER, 2026-08-01, 2026-09-30",
            // 配的是年，整季不够
            "YEAR,    2025-01-01, 2025-09-30",
            "YEAR,    2025-04-01, 2025-12-31",
    })
    void anythingElseIsRejected(DisclosureWholePeriod period, String from, String to) {
        rejected(rule, bySpec().range(from, to), with(period), RANGE);
    }

    /** 以它为行、列，或者按它设了条件，都算“用到”；V0.14：材质也在内。 */
    @ParameterizedTest
    @ValueSource(strings = {"MATERIAL", "SPEC", "THICKNESS", "WIDTH", "WALL_THICKNESS", "DIM2"})
    void appliesToEverySubProductDimensionHoweverItIsUsed(String sub) {
        ShapeContext tenDay = with(DisclosureWholePeriod.TEN_DAY);
        rejected(rule, Shapes.query().rows(sub).range("2026-11-01", "2026-11-23"), tenDay, RANGE);
        rejected(rule, Shapes.query().cols(sub).range("2026-11-01", "2026-11-23"), tenDay, RANGE);
        rejected(rule, Shapes.query().rows("TIME").grain("MONTH").filter(sub, "X").range("2026-11-01", "2026-11-23"),
                tenDay, RANGE);
        accepted(rule, Shapes.query().rows(sub).range("2026-11-01", "2026-11-20"), tenDay);
        accepted(rule, Shapes.query().filter(sub, "X").range("2026-11-01", "2026-11-20"), tenDay);
    }

    @Test
    void productLevelAndAboveMayUseAnyRange() {
        ShapeContext month = with(DisclosureWholePeriod.MONTH);
        accepted(rule, Shapes.query().rows("PRODUCT").range("2026-11-03", "2026-11-23"), month);
        accepted(rule, Shapes.query().rows("CATEGORY").range("2026-11-23", "2026-11-23"), month);
        accepted(rule, Shapes.query().rows("TIME").grain("DAY").filter("PRODUCT", "700101")
                .range("2026-11-03", "2026-11-23"), month);
        accepted(rule, Shapes.query().rows("TIME").grain("WEEK").range("2026-11-03", "2026-11-23"), month);
    }

    /** 取哪一级读配置：同一个范围，配成旬可以，配成月不行。 */
    @Test
    void levelComesFromTheCategoryConfigurationNotAConstant() {
        Shapes tenDays = bySpec().range("2026-11-11", "2026-11-20");
        accepted(rule, tenDays, with(DisclosureWholePeriod.TEN_DAY));
        rejected(rule, tenDays, with(DisclosureWholePeriod.MONTH), RANGE);
        rejected(rule, tenDays, with(DisclosureWholePeriod.QUARTER), RANGE);
        rejected(rule, tenDays, with(DisclosureWholePeriod.YEAR), RANGE);
    }

    @ParameterizedTest(name = "整周期取 {0}，按 {1} 展开：{2}")
    @CsvSource({
            "TEN_DAY, DAY,     false",
            "TEN_DAY, WEEK,    false",
            "TEN_DAY, TEN_DAY, true",
            "TEN_DAY, MONTH,   true",
            "TEN_DAY, QUARTER, true",
            "TEN_DAY, YEAR,    true",
            "MONTH,   DAY,     false",
            "MONTH,   WEEK,    false",
            "MONTH,   TEN_DAY, false",
            "MONTH,   MONTH,   true",
            "MONTH,   QUARTER, true",
            "QUARTER, MONTH,   false",
            "QUARTER, QUARTER, true",
            "YEAR,    QUARTER, false",
            "YEAR,    YEAR,    true",
    })
    void timeGrainMustBeAWholePeriodNotFinerThanTheConfiguredOne(DisclosureWholePeriod period, String grain,
                                                                 boolean ok) {
        Shapes shapes = Shapes.query().rows("SPEC").cols("TIME").grain(grain).filter("PRODUCT", "700101")
                .range("2025-01-01", "2025-12-31");
        if (ok) {
            accepted(rule, shapes, with(period));
        } else {
            rejected(rule, shapes, with(period), GRAIN);
        }
    }
}
