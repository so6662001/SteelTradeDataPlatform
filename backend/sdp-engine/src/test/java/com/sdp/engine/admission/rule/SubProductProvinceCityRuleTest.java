package com.sdp.engine.admission.rule;

import static com.sdp.engine.admission.rule.RuleAssert.accepted;
import static com.sdp.engine.admission.rule.RuleAssert.rejected;

import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.Shapes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 需求 21.21（V0.21）：品名以下的维度或条件和省、地级市同时出现的查询形态一律拒绝，地区只接受全国。临时限制。
 */
class SubProductProvinceCityRuleTest {

    private static final QueryRejectReason REASON = QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY;

    private final SubProductProvinceCityRule rule = new SubProductProvinceCityRule();

    /** 品名以下的每一个维度 × 省、地级市，四种用法：维度×维度、维度×地区条件、条件×地区维度、条件×地区条件。 */
    @ParameterizedTest(name = "{0} × {1}")
    @CsvSource({
            "MATERIAL, PROVINCE", "MATERIAL, CITY",
            "SPEC, PROVINCE", "SPEC, CITY",
            "THICKNESS, PROVINCE", "THICKNESS, CITY",
            "WIDTH, PROVINCE", "WIDTH, CITY",
            "WALL_THICKNESS, PROVINCE", "WALL_THICKNESS, CITY",
            "DIM2, PROVINCE", "DIM2, CITY",
    })
    void everySubProductDimensionWithProvinceOrCityIsRejected(String sub, String region) {
        rejected(rule, Shapes.query().rows(sub).cols(region), REASON);
        rejected(rule, Shapes.query().rows(region).cols(sub), REASON);
        rejected(rule, Shapes.query().rows(sub).filter(region, "320000"), REASON);
        // 条件取数：按规格、壁厚等设条件再按地区看
        rejected(rule, Shapes.query().rows(region).filter(sub, "X"), REASON);
        rejected(rule, Shapes.query().rows("TIME").grain("MONTH").filter(sub, "X").filter(region, "320000"), REASON);
        // 选定了品名也一样
        rejected(rule, Shapes.query().rows(sub).cols(region).filter("PRODUCT", "700101"), REASON);
    }

    @Test
    void selectingASingleProvinceIsStillRejected() {
        rejected(rule, Shapes.query().rows("SPEC").filter("PRODUCT", "700101").filter("PROVINCE", "320000"), REASON);
        rejected(rule, Shapes.query().rows("SPEC").filter("PRODUCT", "700101").filter("CITY", "320100"), REASON);
    }

    @ParameterizedTest
    @ValueSource(strings = {"MATERIAL", "SPEC", "THICKNESS", "WIDTH", "WALL_THICKNESS", "DIM2"})
    void nationalSubProductQueryIsAccepted(String sub) {
        accepted(rule, Shapes.query().rows(sub).filter("PRODUCT", "700101"));
        accepted(rule, Shapes.query().rows(sub).cols("NATION").filter("PRODUCT", "700101"));
        accepted(rule, Shapes.query().rows("TIME").grain("MONTH").filter(sub, "X").filter("PRODUCT", "700101"));
    }

    @Test
    void productLevelAndAboveIsNotThisRulesBusiness() {
        accepted(rule, Shapes.query().rows("PROVINCE").cols("PRODUCT"));
        accepted(rule, Shapes.query().rows("CITY").cols("CATEGORY"));
        accepted(rule, Shapes.query().rows("PROVINCE"));
    }

    /** 销售大区归另一条规则：这一条不管，以后放开省、市时那一条照旧。 */
    @Test
    void salesRegionIsLeftToTheOtherRule() {
        accepted(rule, Shapes.query().rows("SPEC").cols("SALES_REGION"));
    }
}
