package com.sdp.access.rule;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.rule.UploadRuleEvaluator.Match;
import com.sdp.access.rule.UploadRuleEvaluator.Verdict;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class UploadRuleEvaluatorTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 20);

    private static UploadRuleCondition include(UploadRuleDim dim, UploadRuleOp op, String... values) {
        return new UploadRuleCondition(UploadRuleMode.INCLUDE, dim, op, List.of(values));
    }

    private static UploadRuleCondition exclude(UploadRuleDim dim, UploadRuleOp op, String... values) {
        return new UploadRuleCondition(UploadRuleMode.EXCLUDE, dim, op, List.of(values));
    }

    /** 一行热轧板卷（板材、按吨位）：仓库 WH01 在上海浦东，流向苏州，终端客户，32.5 吨，厚 4.5、宽 1500。 */
    private static UploadRuleRow plate() {
        return new UploadRuleRow(DAY, "HRC", "1001", "Q235B", "11", "WH01", "310115", "320500", "终端", "TONNAGE",
                "PLATE", null, new BigDecimal("32.5"), null,
                Map.of(UploadRuleDim.THICKNESS, new BigDecimal("4.5"), UploadRuleDim.WIDTH, new BigDecimal("1500")));
    }

    /** 一行非钢材（按数量）：没有重量，数量 800。 */
    private static UploadRuleRow nonSteel() {
        return new UploadRuleRow(DAY, "FASTENER", "9001", null, "31", "WH02", "320500", null, null, "QUANTITY",
                "OTHER", null, null, new BigDecimal("800"), Map.of());
    }

    /** 品名还没对上标准值的一行：大类、品名、计量类型、模板都不知道。 */
    private static UploadRuleRow unmapped() {
        return new UploadRuleRow(DAY, null, null, null, null, "WH01", null, null, null, null, null, null,
                new BigDecimal("3"), null, Map.of());
    }

    private static Match match(UploadRuleCondition condition, UploadRuleRow row) {
        return UploadRuleEvaluator.match(condition, row, false);
    }

    @Test
    void 没有条件_全都留下() {
        assertThat(UploadRuleEvaluator.evaluate(List.of(), plate(), false)).isEqualTo(new Verdict(true, false));
        assertThat(UploadRuleEvaluator.evaluate(List.of(), unmapped(), true)).isEqualTo(new Verdict(true, false));
    }

    @Test
    void 只上传的条件都要符合_有一个不符合就过滤() {
        List<UploadRuleCondition> rule = List.of(include(UploadRuleDim.CATEGORY, UploadRuleOp.IN, "HRC", "CRC"),
                include(UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, "WH01", "WH03"));

        assertThat(UploadRuleEvaluator.evaluate(rule, plate(), false)).isEqualTo(new Verdict(true, false));
        assertThat(UploadRuleEvaluator.evaluate(rule, nonSteel(), false)).isEqualTo(new Verdict(false, false));
    }

    @Test
    void 排除优先_符合只上传又命中排除的过滤() {
        List<UploadRuleCondition> rule = List.of(include(UploadRuleDim.CATEGORY, UploadRuleOp.IN, "HRC"),
                exclude(UploadRuleDim.MILL, UploadRuleOp.IN, "11"));

        assertThat(UploadRuleEvaluator.evaluate(rule, plate(), false)).isEqualTo(new Verdict(false, false));
        assertThat(UploadRuleEvaluator.evaluate(List.of(exclude(UploadRuleDim.MILL, UploadRuleOp.IN, "12")), plate(),
                false)).isEqualTo(new Verdict(true, false));
    }

    @Test
    void 排除的条件命中任何一个就过滤() {
        List<UploadRuleCondition> rule = List.of(exclude(UploadRuleDim.MILL, UploadRuleOp.IN, "99"),
                exclude(UploadRuleDim.CUSTOMER_TYPE, UploadRuleOp.IN, "终端"));

        assertThat(UploadRuleEvaluator.evaluate(rule, plate(), false).kept()).isFalse();
    }

    @Test
    void 判断不了的条件不过滤_但数出来_命中别的排除照样过滤() {
        UploadRuleCondition category = include(UploadRuleDim.CATEGORY, UploadRuleOp.IN, "HRC");
        assertThat(match(category, unmapped())).isEqualTo(Match.UNKNOWN);
        assertThat(UploadRuleEvaluator.evaluate(List.of(category), unmapped(), false))
                .isEqualTo(new Verdict(true, true));
        assertThat(UploadRuleEvaluator.evaluate(List.of(exclude(UploadRuleDim.MILL, UploadRuleOp.IN, "11")),
                unmapped(), false)).isEqualTo(new Verdict(true, true));
        assertThat(UploadRuleEvaluator.evaluate(
                List.of(category, exclude(UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, "WH01")), unmapped(), false))
                .isEqualTo(new Verdict(false, false));
        // 选填的流向地、客户类型没传
        assertThat(match(include(UploadRuleDim.DEST_REGION, UploadRuleOp.IN, "320000"), nonSteel()))
                .isEqualTo(Match.UNKNOWN);
        assertThat(match(exclude(UploadRuleDim.CUSTOMER_TYPE, UploadRuleOp.IN, "贸易商"), nonSteel()))
                .isEqualTo(Match.UNKNOWN);
    }

    @Test
    void 编码类的维度_在取值里就算符合() {
        assertThat(match(include(UploadRuleDim.PRODUCT, UploadRuleOp.IN, "1001", "1002"), plate()))
                .isEqualTo(Match.MATCH);
        assertThat(match(include(UploadRuleDim.PRODUCT, UploadRuleOp.IN, "1002"), plate())).isEqualTo(Match.NO_MATCH);
        assertThat(match(include(UploadRuleDim.MATERIAL, UploadRuleOp.IN, "Q235B"), plate())).isEqualTo(Match.MATCH);
        assertThat(match(include(UploadRuleDim.MATERIAL, UploadRuleOp.IN, "q235b"), plate()))
                .isEqualTo(Match.NO_MATCH);
        assertThat(match(include(UploadRuleDim.CUSTOMER_TYPE, UploadRuleOp.IN, "终端"), plate())).isEqualTo(Match.MATCH);
        assertThat(match(include(UploadRuleDim.MEASURE_TYPE, UploadRuleOp.IN, "TONNAGE"), plate()))
                .isEqualTo(Match.MATCH);
        assertThat(match(include(UploadRuleDim.MEASURE_TYPE, UploadRuleOp.IN, "TONNAGE"), nonSteel()))
                .isEqualTo(Match.NO_MATCH);
    }

    @Test
    void 地区按上下级比_选省管到下面的市和区县_选市管到下面的区县_选区县只管它自己() {
        UploadRuleRow row = plate();
        assertThat(match(include(UploadRuleDim.WAREHOUSE_REGION, UploadRuleOp.IN, "310000"), row))
                .isEqualTo(Match.MATCH);
        assertThat(match(include(UploadRuleDim.WAREHOUSE_REGION, UploadRuleOp.IN, "310100"), row))
                .isEqualTo(Match.MATCH);
        assertThat(match(include(UploadRuleDim.WAREHOUSE_REGION, UploadRuleOp.IN, "310115"), row))
                .isEqualTo(Match.MATCH);
        assertThat(match(include(UploadRuleDim.WAREHOUSE_REGION, UploadRuleOp.IN, "310101"), row))
                .isEqualTo(Match.NO_MATCH);
        assertThat(match(include(UploadRuleDim.WAREHOUSE_REGION, UploadRuleOp.IN, "320000", "330000"), row))
                .isEqualTo(Match.NO_MATCH);
        assertThat(match(include(UploadRuleDim.DEST_REGION, UploadRuleOp.IN, "320000"), row)).isEqualTo(Match.MATCH);
        assertThat(match(include(UploadRuleDim.DEST_REGION, UploadRuleOp.IN, "320500"), row)).isEqualTo(Match.MATCH);
        assertThat(match(include(UploadRuleDim.DEST_REGION, UploadRuleOp.IN, "320100"), row))
                .isEqualTo(Match.NO_MATCH);
    }

    @Test
    void 业务日期起点_当天算符合_早一天不符合() {
        assertThat(match(include(UploadRuleDim.BIZ_DATE_FROM, UploadRuleOp.GTE, "2026-11-20"), plate()))
                .isEqualTo(Match.MATCH);
        assertThat(match(include(UploadRuleDim.BIZ_DATE_FROM, UploadRuleOp.GTE, "2026-11-21"), plate()))
                .isEqualTo(Match.NO_MATCH);
        assertThat(UploadRuleEvaluator.evaluate(
                List.of(include(UploadRuleDim.BIZ_DATE_FROM, UploadRuleOp.GTE, "2026-11-21")), plate(), false).kept())
                .isFalse();
    }

    @Test
    void 单笔吨位_大于和小于都不含边界_非钢材的行不适用() {
        assertThat(match(exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, "32.5"), plate()))
                .isEqualTo(Match.NO_MATCH);
        assertThat(match(exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, "32.499"), plate()))
                .isEqualTo(Match.MATCH);
        assertThat(match(exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.LT, "32.5"), plate()))
                .isEqualTo(Match.NO_MATCH);
        assertThat(match(exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.LT, "32.501"), plate()))
                .isEqualTo(Match.MATCH);
        assertThat(match(exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.LT, "5"), nonSteel()))
                .isEqualTo(Match.NOT_APPLICABLE);
        assertThat(UploadRuleEvaluator.evaluate(List.of(exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.LT, "5")),
                nonSteel(), false)).isEqualTo(new Verdict(true, false));
    }

    @Test
    void 单笔数量_只管非钢材_钢材的行不适用_计量类型不知道的判断不了() {
        assertThat(match(exclude(UploadRuleDim.LINE_QUANTITY, UploadRuleOp.GT, "799"), nonSteel()))
                .isEqualTo(Match.MATCH);
        assertThat(match(exclude(UploadRuleDim.LINE_QUANTITY, UploadRuleOp.GT, "800"), nonSteel()))
                .isEqualTo(Match.NO_MATCH);
        assertThat(match(exclude(UploadRuleDim.LINE_QUANTITY, UploadRuleOp.GT, "1"), plate()))
                .isEqualTo(Match.NOT_APPLICABLE);
        assertThat(match(exclude(UploadRuleDim.LINE_QUANTITY, UploadRuleOp.GT, "1"), unmapped()))
                .isEqualTo(Match.UNKNOWN);
    }

    @Test
    void 销售按日汇总上传时_单笔吨位和单笔数量平台这一头不执行_别的条件照样执行() {
        UploadRuleCondition weight = exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, "10");
        UploadRuleCondition quantity = exclude(UploadRuleDim.LINE_QUANTITY, UploadRuleOp.GT, "10");

        assertThat(UploadRuleEvaluator.match(weight, plate(), true)).isEqualTo(Match.NOT_APPLICABLE);
        assertThat(UploadRuleEvaluator.match(quantity, nonSteel(), true)).isEqualTo(Match.NOT_APPLICABLE);
        assertThat(UploadRuleEvaluator.evaluate(List.of(weight), plate(), true)).isEqualTo(new Verdict(true, false));
        assertThat(UploadRuleEvaluator.evaluate(List.of(weight), plate(), false)).isEqualTo(new Verdict(false, false));
        assertThat(UploadRuleEvaluator.evaluate(
                List.of(weight, exclude(UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, "WH01")), plate(), true).kept())
                .isFalse();
    }

    @Test
    void 规格范围_下限含上限不含_只对对应模板的品名生效() {
        assertThat(match(exclude(UploadRuleDim.THICKNESS, UploadRuleOp.BETWEEN, "4.5", "6"), plate()))
                .isEqualTo(Match.MATCH);
        assertThat(match(exclude(UploadRuleDim.THICKNESS, UploadRuleOp.BETWEEN, "2", "4.5"), plate()))
                .isEqualTo(Match.NO_MATCH);
        assertThat(match(include(UploadRuleDim.WIDTH, UploadRuleOp.BETWEEN, "1000", "1501"), plate()))
                .isEqualTo(Match.MATCH);
        // 板材的行不受直径、壁厚条件的影响
        assertThat(match(include(UploadRuleDim.DIAMETER, UploadRuleOp.BETWEEN, "12", "25"), plate()))
                .isEqualTo(Match.NOT_APPLICABLE);
        assertThat(match(exclude(UploadRuleDim.WALL_THICKNESS, UploadRuleOp.BETWEEN, "0", "100"), plate()))
                .isEqualTo(Match.NOT_APPLICABLE);
        assertThat(UploadRuleEvaluator.evaluate(
                List.of(include(UploadRuleDim.DIAMETER, UploadRuleOp.BETWEEN, "12", "25")), plate(), false))
                .isEqualTo(new Verdict(true, false));
        assertThat(match(exclude(UploadRuleDim.THICKNESS, UploadRuleOp.BETWEEN, "2", "6"), nonSteel()))
                .isEqualTo(Match.NOT_APPLICABLE);
    }

    @Test
    void 规格范围_板材的行没有传厚度_或者品名没对上_判断不了() {
        UploadRuleRow noThickness = new UploadRuleRow(DAY, "HRC", "1001", null, null, "WH01", null, null, null,
                "TONNAGE", "PLATE", null, BigDecimal.ONE, null, Map.of());
        UploadRuleCondition thickness = exclude(UploadRuleDim.THICKNESS, UploadRuleOp.BETWEEN, "2", "6");

        assertThat(match(thickness, noThickness)).isEqualTo(Match.UNKNOWN);
        assertThat(match(thickness, unmapped())).isEqualTo(Match.UNKNOWN);
        assertThat(UploadRuleEvaluator.evaluate(List.of(thickness), noThickness, false))
                .isEqualTo(new Verdict(true, true));
    }

    @Test
    void 型材的负差范围只对配置为负差段的品名生效_公斤数范围只对配置为公斤段的品名生效() {
        UploadRuleRow negBand = new UploadRuleRow(DAY, "SECTION", "3001", null, null, "WH01", null, null, null,
                "TONNAGE", "SECTION", "NEG_BAND", BigDecimal.ONE, null,
                Map.of(UploadRuleDim.NEG_TOLERANCE_PCT, new BigDecimal("4")));
        UploadRuleRow kgBand = new UploadRuleRow(DAY, "SECTION", "3002", null, null, "WH01", null, null, null,
                "TONNAGE", "SECTION", "KG_BAND", BigDecimal.ONE, null,
                Map.of(UploadRuleDim.UNIT_WEIGHT_KG, new BigDecimal("17.2")));
        UploadRuleCondition neg = exclude(UploadRuleDim.NEG_TOLERANCE_PCT, UploadRuleOp.BETWEEN, "3", "5");
        UploadRuleCondition kg = exclude(UploadRuleDim.UNIT_WEIGHT_KG, UploadRuleOp.BETWEEN, "10", "20");

        assertThat(match(neg, negBand)).isEqualTo(Match.MATCH);
        assertThat(match(neg, kgBand)).isEqualTo(Match.NOT_APPLICABLE);
        assertThat(match(kg, kgBand)).isEqualTo(Match.MATCH);
        assertThat(match(kg, negBand)).isEqualTo(Match.NOT_APPLICABLE);
    }
}
