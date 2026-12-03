package com.sdp.engine.admission.rule;

import static com.sdp.engine.admission.rule.RuleAssert.accepted;
import static com.sdp.engine.admission.rule.RuleAssert.context;
import static com.sdp.engine.admission.rule.RuleAssert.granularity;
import static com.sdp.engine.admission.rule.RuleAssert.rebar;
import static com.sdp.engine.admission.rule.RuleAssert.rejected;
import static com.sdp.engine.admission.rule.RuleAssert.widest;

import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.Shapes;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * 规格层级不超过大类开放的层级（PV-61），也不超过品名当前的标准化深度（PV-63、OQ-175）。
 */
class SpecLevelRuleTest {

    private final SpecLevelRule rule = new SpecLevelRule();

    private static DisclosureGranularity upTo(DisclosureSpecLevel level) {
        return granularity(DisclosureRegionGrain.CITY, DisclosureTimeGrain.DAY, level, DisclosureWholePeriod.TEN_DAY);
    }

    private static Shapes by(String dim) {
        return Shapes.query().rows(dim).filter("PRODUCT", "700101");
    }

    @ParameterizedTest(name = "大类开放到 {0}，查 {1}：{2}")
    @CsvSource({
            "PRODUCT,   MATERIAL, false",
            "PRODUCT,   SPEC,     false",
            "MATERIAL,  MATERIAL, true",
            "MATERIAL,  SPEC,     false",
            "SPEC_BAND, MATERIAL, true",
            "SPEC_BAND, SPEC,     true",
    })
    void categorySpecLevelLimitsTheDimension(DisclosureSpecLevel open, String dim, boolean ok) {
        if (ok) {
            accepted(rule, by(dim), context(upTo(open)));
            accepted(rule, Shapes.query().filter(dim, "X").filter("PRODUCT", "700101"), context(upTo(open)));
        } else {
            rejected(rule, by(dim), context(upTo(open)), QueryRejectReason.SPEC_LEVEL_NOT_OPEN);
            rejected(rule, Shapes.query().filter(dim, "X").filter("PRODUCT", "700101"), context(upTo(open)),
                    QueryRejectReason.SPEC_LEVEL_NOT_OPEN);
        }
    }

    @ParameterizedTest(name = "品名标准化深度 L{0}，查 {1}：{2}")
    @CsvSource({
            "1, MATERIAL, false",
            "2, MATERIAL, false",
            "3, MATERIAL, true",
            "3, SPEC,     false",
            "4, SPEC,     true",
            "5, SPEC,     true",
    })
    void productDepthLimitsTheDimensionAgain(int depth, String dim, boolean ok) {
        ShapeContext context = context(widest(), rebar(depth));
        if (ok) {
            accepted(rule, by(dim), context);
        } else {
            rejected(rule, by(dim), context, QueryRejectReason.SPEC_LEVEL_BEYOND_DEPTH);
        }
    }

    @Test
    void longTailProductHasNothingBelowIt() {
        ShapeContext context = context(widest(),
                new ShapeContext.ProductContext(700199L, "CONSTRUCTION_STEEL", 5, true, Set.of("SPEC")));
        rejected(rule, by("MATERIAL"), context, QueryRejectReason.SPEC_LEVEL_BEYOND_DEPTH);
        rejected(rule, by("SPEC"), context, QueryRejectReason.SPEC_LEVEL_BEYOND_DEPTH);
    }

    @Test
    void dimensionMustBelongToTheProductsTemplate() {
        ShapeContext plate = context(widest(),
                new ShapeContext.ProductContext(700201L, "HOT_ROLLED_COIL", 4, false, Set.of("THICKNESS", "WIDTH")));
        accepted(rule, by("THICKNESS"), plate);
        accepted(rule, Shapes.query().rows("THICKNESS").cols("WIDTH").filter("PRODUCT", "700201"), plate);
        rejected(rule, by("WALL_THICKNESS"), plate, QueryRejectReason.DIMENSION_NOT_IN_TEMPLATE);
        rejected(rule, by("SPEC"), plate, QueryRejectReason.DIMENSION_NOT_IN_TEMPLATE);
        rejected(rule, by("DIM2"), plate, QueryRejectReason.DIMENSION_NOT_IN_TEMPLATE);
        // 材质不是模板的维度，哪个模板都可以
        accepted(rule, by("MATERIAL"), plate);
    }

    @Test
    void withoutASelectedProductSubProductIsRejected() {
        rejected(rule, Shapes.query().rows("SPEC"), context(widest(), null),
                QueryRejectReason.SUB_PRODUCT_NEEDS_SINGLE_PRODUCT);
    }

    @Test
    void productLevelAndAboveIsNotAffected() {
        accepted(rule, Shapes.query().rows("PRODUCT"), context(upTo(DisclosureSpecLevel.PRODUCT), rebar(1)));
        accepted(rule, Shapes.query().rows("CATEGORY"), context(upTo(DisclosureSpecLevel.PRODUCT), null));
    }
}
