package com.sdp.engine.admission.rule;

import static com.sdp.engine.admission.rule.RuleAssert.accepted;
import static com.sdp.engine.admission.rule.RuleAssert.rejected;

import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.Shapes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 需求 21.21（V0.21）：销售大区只到品名，品名以下不按销售大区出数。定稿。
 */
class SubProductSalesRegionRuleTest {

    private static final QueryRejectReason REASON = QueryRejectReason.SUB_PRODUCT_WITH_SALES_REGION;

    private final SubProductSalesRegionRule rule = new SubProductSalesRegionRule();

    @ParameterizedTest
    @ValueSource(strings = {"MATERIAL", "SPEC", "THICKNESS", "WIDTH", "WALL_THICKNESS", "DIM2"})
    void everySubProductDimensionWithSalesRegionIsRejected(String sub) {
        rejected(rule, Shapes.query().rows(sub).cols("SALES_REGION"), REASON);
        rejected(rule, Shapes.query().rows("SALES_REGION").cols(sub), REASON);
        rejected(rule, Shapes.query().rows(sub).filter("SALES_REGION", "EAST"), REASON);
        rejected(rule, Shapes.query().rows("SALES_REGION").filter(sub, "X"), REASON);
        rejected(rule, Shapes.query().rows("TIME").grain("MONTH").filter(sub, "X").filter("SALES_REGION", "EAST"),
                REASON);
        rejected(rule, Shapes.query().rows(sub).cols("SALES_REGION").filter("PRODUCT", "700101"), REASON);
    }

    @Test
    void salesRegionDownToProductIsNotThisRulesBusiness() {
        accepted(rule, Shapes.query().rows("SALES_REGION").cols("PRODUCT"));
        accepted(rule, Shapes.query().rows("SALES_REGION").cols("CATEGORY"));
        accepted(rule, Shapes.query().rows("SALES_REGION"));
    }

    @Test
    void nationalSubProductQueryIsAccepted() {
        accepted(rule, Shapes.query().rows("SPEC").filter("PRODUCT", "700101"));
    }

    /** 省、市归另一条规则。 */
    @Test
    void provinceAndCityAreLeftToTheOtherRule() {
        accepted(rule, Shapes.query().rows("SPEC").cols("PROVINCE"));
        accepted(rule, Shapes.query().rows("SPEC").cols("CITY"));
    }
}
