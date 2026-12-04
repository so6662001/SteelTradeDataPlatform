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
 * 规则的清单是写死的；和地区有关的四条（需求 21.21 的两条、品名一级暂定的一条、只要用到地区就拒绝的暂定的一条）
 * 互相不依赖，各自可以单独拿掉。
 */
class QueryRulesTest {

    @Test
    void ruleListIsFixed() {
        assertThat(QueryRules.SHAPE).extracting(rule -> rule.getClass().getSimpleName()).containsExactly(
                "SubProductProvinceCityRule", "SubProductSalesRegionRule", "ProductRegionCrossProvisionalRule",
                "SubNationalRegionProvisionalRule", "SubProductSingleProductRule");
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

    private static List<ShapeRule> without(Class<?>... removed) {
        List<Class<?>> gone = List.of(removed);
        List<ShapeRule> rules = QueryRules.SHAPE.stream().filter(rule -> !gone.contains(rule.getClass())).toList();
        assertThat(rules).hasSize(QueryRules.SHAPE.size() - removed.length);
        return rules;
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

    /** 三条临时的（省市、品名一级、只要用到地区）以后都放开时，销售大区那一条（定稿）照旧拦销售大区。 */
    @Test
    void salesRegionStaysBlockedWithoutTheProvinceCityRule() {
        List<ShapeRule> rules = without(SubProductProvinceCityRule.class, ProductRegionCrossProvisionalRule.class,
                SubNationalRegionProvisionalRule.class);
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

    // ================= 只要用到地区就拒绝的那一条（暂定，OQ-412） =================

    /**
     * 同时命中几条时报更具体的那个：品名以下 × 省、市 → 品名以下 × 销售大区 → 品名 × 地区 → 只要用到地区。
     * 前三条没有说到的形态（大类 × 地区、不分品类的地区合计、只设地区条件）报最后这一条。
     */
    @ParameterizedTest(name = "{0} / {1} / 条件 {2} → {3}")
    @CsvSource({
            "SPEC, PROVINCE, PRODUCT, SUB_PRODUCT_WITH_PROVINCE_CITY",
            "MATERIAL, CITY, PRODUCT, SUB_PRODUCT_WITH_PROVINCE_CITY",
            "SPEC, SALES_REGION, PRODUCT, SUB_PRODUCT_WITH_SALES_REGION",
            "PRODUCT, PROVINCE, , PRODUCT_WITH_REGION_PROVISIONAL",
            "PRODUCT, CITY, , PRODUCT_WITH_REGION_PROVISIONAL",
            "PRODUCT, SALES_REGION, , PRODUCT_WITH_REGION_PROVISIONAL",
            "TIME, PROVINCE, PRODUCT, PRODUCT_WITH_REGION_PROVISIONAL",
            "CATEGORY, PROVINCE, , SUB_NATIONAL_REGION_PROVISIONAL",
            "CATEGORY, CITY, , SUB_NATIONAL_REGION_PROVISIONAL",
            "CATEGORY, SALES_REGION, , SUB_NATIONAL_REGION_PROVISIONAL",
            "MEASURE, PROVINCE, , SUB_NATIONAL_REGION_PROVISIONAL",
            "TIME, CITY, , SUB_NATIONAL_REGION_PROVISIONAL",
            "TIME, SALES_REGION, CATEGORY, SUB_NATIONAL_REGION_PROVISIONAL",
    })
    void moreSpecificReasonComesFirst(String row, String col, String filtered, QueryRejectReason reason) {
        Shapes shapes = Shapes.query().rows(row).cols(col);
        if ("TIME".equals(row)) {
            shapes.grain("MONTH");
        }
        if (filtered != null) {
            shapes.filter(filtered, "PRODUCT".equals(filtered) ? "700101" : "PIPE");
        }
        assertThat(firstReason(QueryRules.SHAPE, shapes.shape())).isEqualTo(reason);
    }

    /** 只设地区条件、不展开，也是按同样的顺序报。 */
    @Test
    void regionAsFilterOnlyFollowsTheSameOrder() {
        assertThat(firstReason(QueryRules.SHAPE, Shapes.query().rows("SPEC").filter("PRODUCT", "700101")
                .filter("PROVINCE", "A").shape())).isEqualTo(QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY);
        assertThat(firstReason(QueryRules.SHAPE, Shapes.query().rows("PRODUCT").filter("CITY", "A").shape()))
                .isEqualTo(QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL);
        assertThat(firstReason(QueryRules.SHAPE, Shapes.query().rows("CATEGORY").filter("CITY", "A").shape()))
                .isEqualTo(QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL);
        assertThat(firstReason(QueryRules.SHAPE, Shapes.query().filter("SALES_REGION", "A").shape()))
                .isEqualTo(QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL);
    }

    /**
     * 把这一条拿掉（联立检查通过、业务方确认以后可能这样）：另外三条照旧拦它们各自的形态，原因不变；
     * 大类 × 地区、不分品类的地区合计这时没有别的规则拦——也就是说现在拦住它们的只有这一条。
     */
    @Test
    void theOtherThreeAreUntouchedWithoutTheSubNationalRule() {
        List<ShapeRule> rules = without(SubNationalRegionProvisionalRule.class);
        assertThat(firstReason(rules, Shapes.query().rows("SPEC").cols("PROVINCE").filter("PRODUCT", "700101")
                .shape())).isEqualTo(QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY);
        assertThat(firstReason(rules, Shapes.query().rows("MATERIAL").cols("CITY").filter("PRODUCT", "700101")
                .shape())).isEqualTo(QueryRejectReason.SUB_PRODUCT_WITH_PROVINCE_CITY);
        assertThat(firstReason(rules, Shapes.query().rows("SPEC").cols("SALES_REGION").filter("PRODUCT", "700101")
                .shape())).isEqualTo(QueryRejectReason.SUB_PRODUCT_WITH_SALES_REGION);
        assertThat(firstReason(rules, Shapes.query().rows("PRODUCT").cols("PROVINCE").shape()))
                .isEqualTo(QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL);
        assertThat(firstReason(rules, Shapes.query().rows("SALES_REGION").filter("PRODUCT", "700101").shape()))
                .isEqualTo(QueryRejectReason.PRODUCT_WITH_REGION_PROVISIONAL);

        assertThat(firstReason(rules, Shapes.query().rows("PROVINCE").cols("CATEGORY").shape())).isNull();
        assertThat(firstReason(rules, Shapes.query().rows("CITY").shape())).isNull();
        assertThat(firstReason(rules, Shapes.query().rows("CATEGORY").filter("SALES_REGION", "A").shape())).isNull();
    }

    /** 反过来，把另外三条都拿掉，这一条自己也拦得住它们的形态（都用到了地区）。 */
    @ParameterizedTest(name = "{0} × {1}")
    @CsvSource({"SPEC, PROVINCE", "MATERIAL, CITY", "SPEC, SALES_REGION", "PRODUCT, PROVINCE", "PRODUCT, CITY",
        "PRODUCT, SALES_REGION", "CATEGORY, PROVINCE"})
    void subNationalRuleAloneBlocksEverythingTheOtherThreeBlock(String dim, String region) {
        List<ShapeRule> rules = without(SubProductProvinceCityRule.class, SubProductSalesRegionRule.class,
                ProductRegionCrossProvisionalRule.class);
        Shapes shapes = Shapes.query().rows(dim).cols(region);
        if (!"PRODUCT".equals(dim) && !"CATEGORY".equals(dim)) {
            shapes.filter("PRODUCT", "700101");
        }
        assertThat(firstReason(rules, shapes.shape())).isEqualTo(QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL);
    }

    /** 四条里拿掉任何一条，全国范围的表都不受影响（没有哪一条在拦它们）。 */
    @Test
    void nationalTablesPassAllFourRegionRules() {
        for (Shapes shapes : List.of(Shapes.query().rows("CATEGORY"), Shapes.query().rows("CATEGORY").cols("NATION"),
                Shapes.query().rows("PRODUCT").cols("TIME").grain("DAY"),
                Shapes.query().rows("CATEGORY").cols("TIME").grain("MONTH"),
                Shapes.query().rows("SPEC").cols("NATION").filter("PRODUCT", "700101"))) {
            assertThat(firstReason(QueryRules.SHAPE, shapes.shape())).isNull();
        }
    }
}
