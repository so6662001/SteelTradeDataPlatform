package com.sdp.engine.admission.rule;

import static com.sdp.engine.admission.rule.RuleAssert.accepted;
import static com.sdp.engine.admission.rule.RuleAssert.rejected;

import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.Shapes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 暂定规则（OQ-303、OQ-347）：“品名 ×（省、地级市、销售大区）”的交叉一律拒绝，直到业务方定了怎么补。
 */
class ProductRegionCrossProvisionalRuleTest {

    private static final QueryRejectReason REASON = QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL;

    private final ProductRegionCrossProvisionalRule rule = new ProductRegionCrossProvisionalRule();

    @ParameterizedTest
    @ValueSource(strings = {"PROVINCE", "CITY", "SALES_REGION"})
    void productCrossedWithRegionIsRejected(String region) {
        // 品名和地区都作行、列（T-M4-19 证实的“省 × 品名”的表）
        rejected(rule, Shapes.query().rows(region).cols("PRODUCT"), REASON);
        rejected(rule, Shapes.query().rows("PRODUCT").cols(region), REASON);
        rejected(rule, Shapes.query().rows("PRODUCT", region), REASON);
        // 选了品名，再按地区展开
        rejected(rule, Shapes.query().rows(region).filter("PRODUCT", "700101"), REASON);
        rejected(rule, Shapes.query().rows(region).filter("PRODUCT", "700101", "700102"), REASON);
        // 按品名展开，只看选中的几个地区
        rejected(rule, Shapes.query().rows("PRODUCT").filter(region, "A"), REASON);
        // 品名和地区都只作条件，按时间看
        rejected(rule, Shapes.query().rows("TIME").grain("DAY").filter("PRODUCT", "700101").filter(region, "A"),
                REASON);
        // 选了大类也不改变这一点
        rejected(rule, Shapes.query().rows(region).cols("PRODUCT").filter("CATEGORY", "PIPE"), REASON);
    }

    @Test
    void nationalProductQueryIsAccepted() {
        accepted(rule, Shapes.query().rows("PRODUCT"));
        accepted(rule, Shapes.query().rows("PRODUCT").cols("NATION"));
        accepted(rule, Shapes.query().rows("TIME").grain("DAY").filter("PRODUCT", "700101"));
        accepted(rule, Shapes.query().rows("SPEC").filter("PRODUCT", "700101"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROVINCE", "CITY", "SALES_REGION"})
    void categoryLevelAndAboveByRegionIsAccepted(String region) {
        accepted(rule, Shapes.query().rows(region));
        accepted(rule, Shapes.query().rows(region).cols("CATEGORY"));
        accepted(rule, Shapes.query().rows(region).filter("CATEGORY", "PIPE"));
        accepted(rule, Shapes.query().rows("CATEGORY").filter(region, "A"));
    }
}
