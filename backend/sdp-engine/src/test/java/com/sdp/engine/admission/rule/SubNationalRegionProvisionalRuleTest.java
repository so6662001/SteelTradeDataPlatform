package com.sdp.engine.admission.rule;

import static com.sdp.engine.admission.rule.RuleAssert.accepted;
import static com.sdp.engine.admission.rule.RuleAssert.rejected;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.engine.admission.QueryExit;
import com.sdp.engine.admission.QueryRejectReason;
import com.sdp.engine.admission.Shapes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 暂定规则（OQ-412，需求 N-103 待确认；平台加的临时限制）：查询只要用到省、地级市或销售大区，
 * 不管品类到哪一级，一律拒绝；地区只接受全国。全国范围的表不拦。
 */
class SubNationalRegionProvisionalRuleTest {

    private static final QueryRejectReason REASON = QueryRejectReason.SUB_NATIONAL_REGION_PROVISIONAL;

    private final SubNationalRegionProvisionalRule rule = new SubNationalRegionProvisionalRule();

    // ---------------- 拒绝：每个地区层级 × 每种用法 × 品类的每一级 ----------------

    @ParameterizedTest
    @ValueSource(strings = {"PROVINCE", "CITY", "SALES_REGION"})
    void regionWithoutAnyCategoryIsRejected(String region) {
        // 只按地区、不分品类的合计
        rejected(rule, Shapes.query().rows(region), REASON);
        rejected(rule, Shapes.query().cols(region), REASON);
        rejected(rule, Shapes.query().rows(region).cols("MEASURE"), REASON);
        rejected(rule, Shapes.query().rows(region).cols("TIME").grain("MONTH"), REASON);
        rejected(rule, Shapes.query().rows("TIME").grain("DAY").cols(region), REASON);
        rejected(rule, Shapes.query().rows(region).cols("BRAND"), REASON);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROVINCE", "CITY", "SALES_REGION"})
    void regionAsFilterOnlyIsRejected(String region) {
        // 地区只设条件、不展开：只看某个省的表，和分省的表里的一行是同一个数
        rejected(rule, Shapes.query().filter(region, "A"), REASON);
        rejected(rule, Shapes.query().filter(region, "A", "B", "C"), REASON);
        rejected(rule, Shapes.query().rows("CATEGORY").filter(region, "A"), REASON);
        rejected(rule, Shapes.query().rows("TIME").grain("MONTH").filter(region, "A"), REASON);
        rejected(rule, Shapes.query().rows("MEASURE").filter(region, "A"), REASON);
        rejected(rule, Shapes.query().rows("NATION").filter(region, "A"), REASON);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROVINCE", "CITY", "SALES_REGION"})
    void categoryLevelByRegionIsRejected(String region) {
        rejected(rule, Shapes.query().rows(region).cols("CATEGORY"), REASON);
        rejected(rule, Shapes.query().rows("CATEGORY").cols(region), REASON);
        rejected(rule, Shapes.query().rows("CATEGORY", region), REASON);
        rejected(rule, Shapes.query().rows(region).filter("CATEGORY", "PIPE"), REASON);
        rejected(rule, Shapes.query().rows(region).filter("CATEGORY", "PIPE", "CONSTRUCTION_STEEL"), REASON);
        rejected(rule, Shapes.query().rows("CATEGORY").filter("CATEGORY", "PIPE").filter(region, "A"), REASON);
    }

    /** 品名、品名以下带地区的形态，这一条自己也拦得住（另外三条拿掉以后它兜着）。 */
    @ParameterizedTest
    @ValueSource(strings = {"PROVINCE", "CITY", "SALES_REGION"})
    void productLevelAndBelowByRegionIsAlsoRejectedByThisRuleAlone(String region) {
        rejected(rule, Shapes.query().rows(region).cols("PRODUCT"), REASON);
        rejected(rule, Shapes.query().rows("PRODUCT").filter(region, "A"), REASON);
        rejected(rule, Shapes.query().rows(region).filter("PRODUCT", "700101"), REASON);
        rejected(rule, Shapes.query().rows("SPEC").cols(region).filter("PRODUCT", "700101"), REASON);
        rejected(rule, Shapes.query().rows("MATERIAL").filter("PRODUCT", "700101").filter(region, "A"), REASON);
        rejected(rule, Shapes.query().rows("WALL_THICKNESS").cols(region).filter("PRODUCT", "700501"), REASON);
    }

    @Test
    void severalRegionLevelsTogetherAreRejected() {
        rejected(rule, Shapes.query().rows("PROVINCE").cols("CITY"), REASON);
        rejected(rule, Shapes.query().rows("SALES_REGION").filter("PROVINCE", "A"), REASON);
        rejected(rule, Shapes.query().rows("NATION", "PROVINCE"), REASON);
        rejected(rule, Shapes.query().rows("NATION").cols("SALES_REGION"), REASON);
    }

    /** 七个出口结果一样：规则不看出口。 */
    @ParameterizedTest
    @EnumSource(QueryExit.class)
    void everyExitIsRejectedTheSameWay(QueryExit exit) {
        rejected(rule, Shapes.query().exit(exit).rows("PROVINCE"), REASON);
        rejected(rule, Shapes.query().exit(exit).rows("CITY").cols("CATEGORY"), REASON);
        rejected(rule, Shapes.query().exit(exit).rows("CATEGORY").cols("SALES_REGION"), REASON);
        rejected(rule, Shapes.query().exit(exit).rows("CATEGORY").filter("PROVINCE", "A"), REASON);
        rejected(rule, Shapes.query().exit(exit).rows("TIME").grain("MONTH").filter("CITY", "A"), REASON);
        accepted(rule, Shapes.query().exit(exit).rows("CATEGORY"));
        accepted(rule, Shapes.query().exit(exit).rows("CATEGORY").cols("NATION"));
    }

    // ---------------- 不拦：全国范围的表 ----------------

    @Test
    void nationalTablesAreNotBlocked() {
        // 没有地区维度
        accepted(rule, Shapes.query().rows("CATEGORY"));
        accepted(rule, Shapes.query().rows("TIME").grain("DAY"));
        accepted(rule, Shapes.query().rows("MEASURE"));
        accepted(rule, Shapes.query().rows("CATEGORY").cols("TIME").grain("MONTH"));
        accepted(rule, Shapes.query().rows("CATEGORY").cols("BRAND"));
        accepted(rule, Shapes.query().rows("CATEGORY").filter("CATEGORY", "PIPE"));
        // 全国的品名 × 时间、大类 × 时间：这一步不拦（T-M4-19 认为也有问题，业务方没有表态，照旧登记，不由开发线扩大）
        accepted(rule, Shapes.query().rows("PRODUCT").cols("TIME").grain("DAY"));
        accepted(rule, Shapes.query().rows("PRODUCT"));
        accepted(rule, Shapes.query().rows("TIME").grain("MONTH").filter("PRODUCT", "700101"));
        // 全国的品名以下
        accepted(rule, Shapes.query().rows("SPEC").filter("PRODUCT", "700101"));
        accepted(rule, Shapes.query().rows("MATERIAL").cols("TIME").grain("MONTH").filter("PRODUCT", "700101"));
    }

    @Test
    void nationAsTheOnlyRegionIsAccepted() {
        accepted(rule, Shapes.query().rows("NATION"));
        accepted(rule, Shapes.query().rows("CATEGORY").cols("NATION"));
        accepted(rule, Shapes.query().rows("NATION").cols("PRODUCT"));
        accepted(rule, Shapes.query().rows("NATION", "TIME").grain("MONTH").filter("CATEGORY", "PIPE"));
        accepted(rule, Shapes.query().rows("SPEC").cols("NATION").filter("PRODUCT", "700101"));
    }

    /** 提示是固定的话，和原型的说法一致；不带数字。 */
    @Test
    void messageIsFixedAndHasNoNumbers() {
        assertThat(REASON.message()).isEqualTo("分省、分市、销售大区的数暂不提供");
        assertThat(REASON.message().chars().noneMatch(Character::isDigit)).isTrue();
    }
}
