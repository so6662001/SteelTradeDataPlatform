package com.sdp.engine.admission.rule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.QueryRejectedException;
import com.sdp.engine.admission.QueryShape;
import com.sdp.engine.admission.Shapes;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * 规则的清单是写死的；需求 21.21 的两条和暂定的那一条互相不依赖。
 */
class QueryRulesTest {

    @Test
    void ruleListIsFixed() {
        assertThat(QueryRules.SHAPE).extracting(rule -> rule.getClass().getSimpleName()).containsExactly(
                "SubProductProvinceCityRule", "SubProductSalesRegionRule", "ProductRegionCrossProvisionalRule",
                "SubProductSingleProductRule");
        assertThat(QueryRules.SCOPED).extracting(rule -> rule.getClass().getSimpleName()).containsExactly(
                "SpecLevelRule", "WholePeriodRule", "UnfinishedPeriodRule", "OpenRegionGrainRule",
                "OpenTimeGrainRule", "OpenTimeRangeRule");
    }

    /** 不是配置开关：清单改不了，规则类没有任何可以设的东西。 */
    @Test
    void rulesCannotBeSwitchedOffFromOutside() {
        assertThatThrownBy(() -> QueryRules.SHAPE.remove(0)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> QueryRules.SCOPED.clear()).isInstanceOf(UnsupportedOperationException.class);
        List<Object> rules = new ArrayList<>(QueryRules.SHAPE);
        rules.addAll(QueryRules.SCOPED);
        for (Object rule : rules) {
            assertThat(rule.getClass().getDeclaredFields()).as(rule.getClass().getSimpleName())
                    .allMatch(field -> Modifier.isStatic(field.getModifiers()) && Modifier.isFinal(field.getModifiers()));
            assertThat(rule.getClass().getDeclaredConstructors()).hasSize(1);
            assertThat(rule.getClass().getDeclaredConstructors()[0].getParameterCount()).isZero();
        }
    }

    private static QueryRejectReason firstReason(List<ShapeRule> rules, QueryShape shape) {
        for (ShapeRule rule : rules) {
            try {
                rule.check(shape);
            } catch (QueryRejectedException e) {
                return e.reason();
            }
        }
        return null;
    }

    private static List<ShapeRule> without(Class<?> removed) {
        return QueryRules.SHAPE.stream().filter(rule -> rule.getClass() != removed).toList();
    }

    /**
     * 把暂定的那一条拿掉（业务方定了以后可能这样），“品名以下 × 省、市、销售大区”仍然被需求 21.21 的两条拦住。
     */
    @ParameterizedTest(name = "{0} × {1}")
    @CsvSource({
            "SPEC, PROVINCE, SUB_PRODUCT_WITH_PROVINCE_CITY",
            "SPEC, CITY, SUB_PRODUCT_WITH_PROVINCE_CITY",
            "MATERIAL, PROVINCE, SUB_PRODUCT_WITH_PROVINCE_CITY",
            "WALL_THICKNESS, CITY, SUB_PRODUCT_WITH_PROVINCE_CITY",
            "SPEC, SALES_REGION, SUB_PRODUCT_WITH_SALES_REGION",
            "MATERIAL, SALES_REGION, SUB_PRODUCT_WITH_SALES_REGION",
    })
    void subProductByRegionStaysBlockedWithoutTheProvisionalRule(String sub, String region, QueryRejectReason reason) {
        List<ShapeRule> rules = without(ProductRegionCrossProvisionalRule.class);
        assertThat(rules).hasSize(QueryRules.SHAPE.size() - 1);
        assertThat(firstReason(rules, Shapes.query().rows(sub).cols(region).filter("PRODUCT", "700101").shape()))
                .isEqualTo(reason);
        assertThat(firstReason(rules, Shapes.query().rows(region).filter(sub, "X").filter("PRODUCT", "700101")
                .shape())).isEqualTo(reason);
    }

    /** 反过来，把需求 21.21 的两条拿掉，暂定的那一条自己也拦得住这些形态（品名以下必然选了品名）。 */
    @ParameterizedTest(name = "{0} × {1}")
    @CsvSource({"SPEC, PROVINCE", "SPEC, CITY", "SPEC, SALES_REGION", "MATERIAL, PROVINCE"})
    void provisionalRuleAloneAlsoBlocksSubProductByRegion(String sub, String region) {
        List<ShapeRule> rules = QueryRules.SHAPE.stream()
                .filter(rule -> rule.getClass() != SubProductProvinceCityRule.class
                        && rule.getClass() != SubProductSalesRegionRule.class).toList();
        assertThat(firstReason(rules, Shapes.query().rows(sub).cols(region).filter("PRODUCT", "700101").shape()))
                .isEqualTo(QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL);
    }

    /** 省、市那一条以后放开时，销售大区那一条照旧拦销售大区。 */
    @Test
    void salesRegionStaysBlockedWithoutTheProvinceCityRule() {
        List<ShapeRule> rules = QueryRules.SHAPE.stream()
                .filter(rule -> rule.getClass() != SubProductProvinceCityRule.class
                        && rule.getClass() != ProductRegionCrossProvisionalRule.class).toList();
        assertThat(firstReason(rules, Shapes.query().rows("SPEC").cols("SALES_REGION").filter("PRODUCT", "700101")
                .shape())).isEqualTo(QueryRejectReason.SUB_PRODUCT_WITH_SALES_REGION);
        assertThat(firstReason(rules, Shapes.query().rows("SPEC").cols("PROVINCE").filter("PRODUCT", "700101")
                .shape())).isNull();
    }

    /** 同时违反几条时报哪一条：品名以下 × 地区报需求 21.21 的原因，品名 × 地区报暂定的原因。 */
    @Test
    void reasonsWhenSeveralRulesApply() {
        assertThat(firstReason(QueryRules.SHAPE, Shapes.query().rows("SPEC").cols("PROVINCE")
                .filter("PRODUCT", "700101").shape())).isEqualTo(QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY);
        assertThat(firstReason(QueryRules.SHAPE, Shapes.query().rows("SPEC").cols("SALES_REGION")
                .filter("PRODUCT", "700101").shape())).isEqualTo(QueryRejectReason.SUB_PRODUCT_WITH_SALES_REGION);
        assertThat(firstReason(QueryRules.SHAPE, Shapes.query().rows("PRODUCT").cols("PROVINCE").shape()))
                .isEqualTo(QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL);
        assertThat(firstReason(QueryRules.SHAPE, Shapes.query().rows("SPEC").cols("PROVINCE", "SALES_REGION")
                .shape())).isEqualTo(QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY);
    }
}
