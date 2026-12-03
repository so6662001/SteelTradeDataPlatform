package com.sdp.engine.admission.rule;

import static com.sdp.engine.admission.rule.RuleAssert.accepted;
import static com.sdp.engine.admission.rule.RuleAssert.rejected;

import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.Shapes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 用到品名以下的层级，要先选定恰好一个品名。 */
class SubProductSingleProductRuleTest {

    private static final QueryRejectReason REASON = QueryRejectReason.SUB_PRODUCT_NEEDS_SINGLE_PRODUCT;

    private final SubProductSingleProductRule rule = new SubProductSingleProductRule();

    @ParameterizedTest
    @ValueSource(strings = {"MATERIAL", "SPEC", "THICKNESS", "WIDTH", "WALL_THICKNESS", "DIM2"})
    void subProductWithoutExactlyOneProductIsRejected(String sub) {
        rejected(rule, Shapes.query().rows(sub), REASON);
        rejected(rule, Shapes.query().filter(sub, "X"), REASON);
        rejected(rule, Shapes.query().rows(sub).filter("CATEGORY", "PIPE"), REASON);
        rejected(rule, Shapes.query().rows(sub, "PRODUCT"), REASON);
        rejected(rule, Shapes.query().rows(sub).filter("PRODUCT", "700101", "700102"), REASON);
    }

    @Test
    void oneProductIsAccepted() {
        accepted(rule, Shapes.query().rows("SPEC").filter("PRODUCT", "700101"));
        accepted(rule, Shapes.query().filter("MATERIAL", "HRB400E").filter("PRODUCT", "700101"));
    }

    @Test
    void productLevelAndAboveIsNotAffected() {
        accepted(rule, Shapes.query().rows("PRODUCT"));
        accepted(rule, Shapes.query().rows("CATEGORY").filter("PRODUCT", "700101", "700102"));
    }
}
