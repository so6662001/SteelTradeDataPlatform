package com.sdp.engine.admission.rule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.common.params.disclosure.DisclosureSubProductRegion;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.Shapes;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/** 规则测试共用的断言和上下文。 */
final class RuleAssert {

    /** 测试里的“今天”：2026-12-03。 */
    static final LocalDate TODAY = LocalDate.of(2026, 12, 3);

    private RuleAssert() {
    }

    static void rejected(ShapeRule rule, Shapes shapes, QueryRejectReason reason) {
        assertThatThrownBy(() -> rule.check(shapes.shape())).isInstanceOfSatisfying(QueryRejectedException.class,
                e -> {
                    assertThat(e.reason()).isEqualTo(reason);
                    assertThat(e.errorCode()).isEqualTo(CommonErrorCode.INVALID_FIELD_FORMAT);
                });
    }

    static void accepted(ShapeRule rule, Shapes shapes) {
        assertThatCode(() -> rule.check(shapes.shape())).doesNotThrowAnyException();
    }

    static void rejected(ScopedRule rule, Shapes shapes, ShapeContext context, QueryRejectReason reason) {
        assertThatThrownBy(() -> rule.check(shapes.shape(), context)).isInstanceOfSatisfying(
                QueryRejectedException.class, e -> {
                    assertThat(e.reason()).isEqualTo(reason);
                    assertThat(e.errorCode()).isEqualTo(CommonErrorCode.INVALID_FIELD_FORMAT);
                });
    }

    static void accepted(ScopedRule rule, Shapes shapes, ShapeContext context) {
        assertThatCode(() -> rule.check(shapes.shape(), context)).doesNotThrowAnyException();
    }

    /** 披露粒度。品名以下可组合的地区故意给到地级市：规则不得拿它当允许分地区的依据。 */
    static DisclosureGranularity granularity(DisclosureRegionGrain region, DisclosureTimeGrain time,
                                             DisclosureSpecLevel spec, DisclosureWholePeriod wholePeriod) {
        return new DisclosureGranularity(region, time, spec, DisclosureSubProductRegion.valueOf(region.name()),
                wholePeriod);
    }

    /** 最宽的一组：到地级市、到日、到规格段，整周期取旬。 */
    static DisclosureGranularity widest() {
        return granularity(DisclosureRegionGrain.CITY, DisclosureTimeGrain.DAY, DisclosureSpecLevel.SPEC_BAND,
                DisclosureWholePeriod.TEN_DAY);
    }

    static ShapeContext.ProductContext rebar(int depth) {
        return new ShapeContext.ProductContext(700101L, "CONSTRUCTION_STEEL", depth, false, Set.of("SPEC"));
    }

    static ShapeContext context(DisclosureGranularity granularity) {
        return context(granularity, rebar(5));
    }

    static ShapeContext context(DisclosureGranularity granularity, ShapeContext.ProductContext product) {
        return new ShapeContext(TODAY,
                List.of(new ShapeContext.CategoryContext("CONSTRUCTION_STEEL", granularity)), product);
    }

    static ShapeContext context(LocalDate today, DisclosureGranularity... granularities) {
        List<ShapeContext.CategoryContext> categories = new java.util.ArrayList<>();
        for (int i = 0; i < granularities.length; i++) {
            categories.add(new ShapeContext.CategoryContext("C" + i, granularities[i]));
        }
        return new ShapeContext(today, categories, rebar(5));
    }
}
