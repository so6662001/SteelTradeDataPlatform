package com.sdp.engine.admission.rule;

import static com.sdp.engine.admission.rule.RuleAssert.TODAY;
import static com.sdp.engine.admission.rule.RuleAssert.accepted;
import static com.sdp.engine.admission.rule.RuleAssert.context;
import static com.sdp.engine.admission.rule.RuleAssert.granularity;
import static com.sdp.engine.admission.rule.RuleAssert.rejected;
import static com.sdp.engine.admission.rule.RuleAssert.widest;

import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.Shapes;
import java.time.LocalDate;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * PRD 08 第 1.1 节第 2 步：时间和地区不细于该品类开放的粒度（PV-61）。
 */
class OpenGrainRulesTest {

    private static DisclosureGranularity open(DisclosureRegionGrain region, DisclosureTimeGrain time) {
        return granularity(region, time, DisclosureSpecLevel.SPEC_BAND,
                DisclosureWholePeriod.atLeast(time));
    }

    @Nested
    class Region {

        private final OpenRegionGrainRule rule = new OpenRegionGrainRule();
        private final ShapeContext provinceOnly = context(open(DisclosureRegionGrain.PROVINCE, DisclosureTimeGrain.DAY));

        @Test
        void cityIsRejectedWhenTheCategoryOpensDownToProvince() {
            rejected(rule, Shapes.query().rows("CITY"), provinceOnly, QueryRejectReason.REGION_GRAIN_NOT_OPEN);
            rejected(rule, Shapes.query().cols("CITY"), provinceOnly, QueryRejectReason.REGION_GRAIN_NOT_OPEN);
            rejected(rule, Shapes.query().rows("CATEGORY").filter("CITY", "320100"), provinceOnly,
                    QueryRejectReason.REGION_GRAIN_NOT_OPEN);
            rejected(rule, Shapes.query().rows("PROVINCE", "CITY"), provinceOnly,
                    QueryRejectReason.REGION_GRAIN_NOT_OPEN);
        }

        @Test
        void provinceAndNationAreAccepted() {
            accepted(rule, Shapes.query().rows("PROVINCE"), provinceOnly);
            accepted(rule, Shapes.query().rows("NATION"), provinceOnly);
            accepted(rule, Shapes.query().rows("CATEGORY"), provinceOnly);
        }

        @Test
        void cityIsAcceptedWhenTheCategoryOpensDownToCity() {
            accepted(rule, Shapes.query().rows("CITY"), context(widest()));
        }

        /** 涉及几个大类时每一个都要满足：有一个只到省，就不能看地级市。 */
        @Test
        void everyCategoryInvolvedMustAllowIt() {
            ShapeContext mixed = context(TODAY, widest(), open(DisclosureRegionGrain.PROVINCE, DisclosureTimeGrain.DAY));
            rejected(rule, Shapes.query().rows("CITY"), mixed, QueryRejectReason.REGION_GRAIN_NOT_OPEN);
            accepted(rule, Shapes.query().rows("PROVINCE"), mixed);
        }
    }

    @Nested
    class TimeGrain {

        private final OpenTimeGrainRule rule = new OpenTimeGrainRule();

        @ParameterizedTest(name = "大类开放到 {0}，按 {1} 展开：{2}")
        @CsvSource({
                "DAY,     DAY,     true",
                "DAY,     WEEK,    true",
                "WEEK,    DAY,     false",
                "WEEK,    WEEK,    true",
                "WEEK,    TEN_DAY, true",
                "TEN_DAY, DAY,     false",
                "TEN_DAY, WEEK,    false",
                "TEN_DAY, TEN_DAY, true",
                "TEN_DAY, MONTH,   true",
                "MONTH,   DAY,     false",
                "MONTH,   WEEK,    false",
                "MONTH,   TEN_DAY, false",
                "MONTH,   MONTH,   true",
                "MONTH,   QUARTER, true",
                "MONTH,   YEAR,    true",
        })
        void grainFinerThanTheOpenOneIsRejected(DisclosureTimeGrain open, String grain, boolean ok) {
            Shapes shapes = Shapes.query().rows("TIME").cols("CATEGORY").grain(grain);
            ShapeContext context = context(open(DisclosureRegionGrain.CITY, open));
            if (ok) {
                accepted(rule, shapes, context);
            } else {
                rejected(rule, shapes, context, QueryRejectReason.TIME_GRAIN_NOT_OPEN);
            }
        }

        @Test
        void notExpandedByTimeIsNotThisRulesBusiness() {
            accepted(rule, Shapes.query().rows("CATEGORY"),
                    context(open(DisclosureRegionGrain.CITY, DisclosureTimeGrain.MONTH)));
        }

        @Test
        void everyCategoryInvolvedMustAllowIt() {
            ShapeContext mixed = context(TODAY, widest(), open(DisclosureRegionGrain.CITY, DisclosureTimeGrain.TEN_DAY));
            rejected(rule, Shapes.query().rows("TIME").grain("DAY"), mixed, QueryRejectReason.TIME_GRAIN_NOT_OPEN);
            accepted(rule, Shapes.query().rows("TIME").grain("TEN_DAY"), mixed);
        }
    }

    /** 〔自行决定，从严〕最细时间粒度比日粗的大类，时间范围也要由这个粒度的整周期拼成，而且周期已经结束。 */
    @Nested
    class TimeRange {

        private static final QueryRejectReason REASON = QueryRejectReason.TIME_RANGE_NOT_OPEN;

        private final OpenTimeRangeRule rule = new OpenTimeRangeRule();

        private ShapeContext open(DisclosureTimeGrain time) {
            return context(OpenGrainRulesTest.open(DisclosureRegionGrain.CITY, time));
        }

        @Test
        void dayGrainCategoryMayUseAnyRangeIncludingToday() {
            accepted(rule, Shapes.query().rows("CATEGORY").range("2026-11-03", "2026-11-23"),
                    open(DisclosureTimeGrain.DAY));
            accepted(rule, Shapes.query().rows("CATEGORY").range("2026-12-01", "2026-12-03"),
                    open(DisclosureTimeGrain.DAY));
            accepted(rule, Shapes.query().rows("TIME").grain("WEEK").range("2026-11-03", "2026-12-25"),
                    open(DisclosureTimeGrain.DAY));
        }

        @ParameterizedTest(name = "大类开放到 {0}：{1} 至 {2} {3}")
        @CsvSource({
                "TEN_DAY, 2026-11-01, 2026-11-20, true",
                "TEN_DAY, 2026-11-21, 2026-11-30, true",
                // 1 至 23 日减 1 至 20 日就是 21 至 23 日，比旬细
                "TEN_DAY, 2026-11-01, 2026-11-23, false",
                "TEN_DAY, 2026-11-03, 2026-11-20, false",
                "TEN_DAY, 2026-11-23, 2026-11-23, false",
                // 当期没有结束
                "TEN_DAY, 2026-12-01, 2026-12-10, false",
                "MONTH,   2026-11-01, 2026-11-30, true",
                "MONTH,   2026-09-01, 2026-11-30, true",
                "MONTH,   2026-11-01, 2026-11-20, false",
                "MONTH,   2026-11-11, 2026-11-30, false",
                "MONTH,   2026-12-01, 2026-12-31, false",
                // 周一到周日
                "WEEK,    2026-11-23, 2026-11-29, true",
                "WEEK,    2026-11-16, 2026-11-29, true",
                "WEEK,    2026-11-24, 2026-11-29, false",
                "WEEK,    2026-11-23, 2026-11-28, false",
                "WEEK,    2026-11-30, 2026-12-06, false",
        })
        void rangeMustBeWholeFinishedPeriodsOfTheOpenGrain(DisclosureTimeGrain time, String from, String to,
                                                           boolean ok) {
            Shapes shapes = Shapes.query().rows("CATEGORY").range(from, to);
            if (ok) {
                accepted(rule, shapes, open(time));
            } else {
                rejected(rule, shapes, open(time), REASON);
            }
        }

        @Test
        void periodEndingTodayIsNotFinishedYet() {
            Shapes shapes = Shapes.query().rows("CATEGORY").range("2026-12-01", "2026-12-10");
            DisclosureGranularity tenDay = OpenGrainRulesTest.open(DisclosureRegionGrain.CITY,
                    DisclosureTimeGrain.TEN_DAY);
            rejected(rule, shapes, context(LocalDate.of(2026, 12, 10), tenDay), REASON);
            accepted(rule, shapes, context(LocalDate.of(2026, 12, 11), tenDay));
        }

        /** 周和旬、月不嵌套：最细到周的大类按月展开，会切出不满一周的零头。 */
        @Test
        void bucketsOfACoarserGrainMustAlsoFallOnOpenGrainBoundaries() {
            // 2026-10-26（周一）至 2026-11-29（周日）是五个整周，按月展开会切出 10 月 26 至 31 日
            Shapes byMonth = Shapes.query().rows("TIME").grain("MONTH").range("2026-10-26", "2026-11-29");
            rejected(rule, byMonth, open(DisclosureTimeGrain.WEEK), REASON);
            Shapes byWeek = Shapes.query().rows("TIME").grain("WEEK").range("2026-10-26", "2026-11-29");
            accepted(rule, byWeek, open(DisclosureTimeGrain.WEEK));
            // 2027 年 2 月正好是四个整周，按月展开不切出零头
            Shapes february = Shapes.query().rows("TIME").grain("MONTH").range("2027-02-01", "2027-02-28");
            accepted(rule, february, context(LocalDate.of(2027, 3, 5),
                    OpenGrainRulesTest.open(DisclosureRegionGrain.CITY, DisclosureTimeGrain.WEEK)));
            // 旬、月、季互相嵌套：最细到旬的大类按月、按季展开都可以
            accepted(rule, Shapes.query().rows("TIME").grain("MONTH").range("2026-09-11", "2026-11-20"),
                    open(DisclosureTimeGrain.TEN_DAY));
            accepted(rule, Shapes.query().rows("TIME").grain("QUARTER").range("2026-01-01", "2026-11-30"),
                    open(DisclosureTimeGrain.MONTH));
        }

        @Test
        void everyCategoryInvolvedMustAllowIt() {
            ShapeContext mixed = context(TODAY, widest(),
                    OpenGrainRulesTest.open(DisclosureRegionGrain.CITY, DisclosureTimeGrain.TEN_DAY));
            rejected(rule, Shapes.query().rows("CATEGORY").range("2026-11-01", "2026-11-23"), mixed, REASON);
            accepted(rule, Shapes.query().rows("CATEGORY").range("2026-11-01", "2026-11-20"), mixed);
        }
    }
}
