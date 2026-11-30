package com.sdp.masterdata.category;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.error.ErrorCode;
import com.sdp.masterdata.category.CategoryChange.CompatSpec;
import com.sdp.masterdata.category.CategoryChange.Dim2;
import com.sdp.masterdata.category.CategoryDirectory.CompatCheck;
import com.sdp.masterdata.category.CategoryDirectory.UnitMatch;
import com.sdp.masterdata.category.CompatRule.Handling;
import com.sdp.masterdata.category.CompatRule.Verdict;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/**
 * 品类树的规则，一条规则一组用例；每个不允许的改动都要报对应的错误码。
 */
class CategoryRulesTest {

    private static final DimensionTemplate CONSTRUCTION = template(1, "CONSTRUCTION", "建材", false);
    private static final DimensionTemplate SECTION = template(4, DimensionTemplate.SECTION, "型材", false);
    private static final DimensionTemplate OTHER = template(5, DimensionTemplate.OTHER, "其他品类", true);

    private static DimensionTemplate template(long id, String code, String name, boolean allowsQuantity) {
        return new DimensionTemplate(id, code, name, allowsQuantity, (int) id * 10, List.of());
    }

    private static Category category(long id, MeasureType type, CategoryStatus status) {
        return new Category(id, "C" + id, "大类" + id, type == MeasureType.TONNAGE, type, true, 4, (int) id, status, 0);
    }

    private static Product product(String unit, boolean longTail, int depth) {
        return new Product(100, 1, longTail ? CategoryRules.LONG_TAIL_NAME : "螺纹钢", 1, unit, null, null, longTail,
                depth, 10, CategoryStatus.ENABLED, 0);
    }

    private static void assertCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    // ---------------------------------------------------------------- 写法

    @Test
    void 大类编码_大写字母开头_只用大写字母数字下划线_不超过32位() {
        assertThat(CategoryRules.categoryCode("CONSTRUCTION_STEEL")).isEqualTo("CONSTRUCTION_STEEL");
        assertThat(CategoryRules.isCategoryCode("A")).isTrue();
        assertThat(CategoryRules.isCategoryCode("A".repeat(32))).isTrue();

        for (String bad : new String[] {null, "", "a", "Steel", "1A", "_A", "A-B", "A B", "建筑钢材", "A".repeat(33)}) {
            assertThat(CategoryRules.isCategoryCode(bad)).as(String.valueOf(bad)).isFalse();
            assertCode(() -> CategoryRules.categoryCode(bad), CategoryErrorCode.CHANGE_INVALID);
        }
    }

    @Test
    void 大类名称和品名_收拾空白_不能为空_不超过20个字() {
        assertThat(CategoryRules.categoryName("  建筑   钢材 ")).isEqualTo("建筑 钢材");
        assertThat(CategoryRules.productName(" 螺纹钢\t")).isEqualTo("螺纹钢");
        assertThat(CategoryRules.productName("钢".repeat(20))).hasSize(20);

        assertCode(() -> CategoryRules.categoryName(" "), CategoryErrorCode.CHANGE_INVALID);
        assertCode(() -> CategoryRules.categoryName(null), CategoryErrorCode.CHANGE_INVALID);
        assertCode(() -> CategoryRules.categoryName("钢".repeat(21)), CategoryErrorCode.CHANGE_INVALID);
        assertCode(() -> CategoryRules.productName(""), CategoryErrorCode.CHANGE_INVALID);
        assertCode(() -> CategoryRules.productName("钢".repeat(21)), CategoryErrorCode.CHANGE_INVALID);
        assertCode(() -> CategoryRules.productName("#7001"), CategoryErrorCode.CHANGE_INVALID);
    }

    @Test
    void 品名不能叫其他品名_那是归口项() {
        assertCode(() -> CategoryRules.productName("其他品名"), CategoryErrorCode.LONG_TAIL_PROTECTED);
        assertCode(() -> CategoryRules.productName(" 其他品名 "), CategoryErrorCode.LONG_TAIL_PROTECTED);
    }

    @Test
    void 目标深度2到5_排序号不为负() {
        assertThat(CategoryRules.targetDepth(2)).isEqualTo(2);
        assertThat(CategoryRules.targetDepth(5)).isEqualTo(5);
        assertCode(() -> CategoryRules.targetDepth(1), CategoryErrorCode.CHANGE_INVALID);
        assertCode(() -> CategoryRules.targetDepth(6), CategoryErrorCode.CHANGE_INVALID);

        assertThat(CategoryRules.sortNo(0)).isZero();
        assertCode(() -> CategoryRules.sortNo(-1), CategoryErrorCode.CHANGE_INVALID);
        assertCode(() -> CategoryRules.sortNo(1_000_001), CategoryErrorCode.CHANGE_INVALID);
    }

    // ---------------------------------------------------------------- 计量

    @Test
    void 钢材只能按吨位_非钢材两种都行() {
        assertThatCode(() -> CategoryRules.measure(true, MeasureType.TONNAGE)).doesNotThrowAnyException();
        assertThatCode(() -> CategoryRules.measure(false, MeasureType.TONNAGE)).doesNotThrowAnyException();
        assertThatCode(() -> CategoryRules.measure(false, MeasureType.QUANTITY)).doesNotThrowAnyException();

        assertCode(() -> CategoryRules.measure(true, MeasureType.QUANTITY), CategoryErrorCode.MEASURE_RULE_VIOLATED);
        assertCode(() -> CategoryRules.measure(false, null), CategoryErrorCode.CHANGE_INVALID);
    }

    @Test
    void 前四个模板只用于吨位_按数量计量只能归其他模板() {
        assertThatCode(() -> CategoryRules.templateFor(CONSTRUCTION, MeasureType.TONNAGE)).doesNotThrowAnyException();
        assertThatCode(() -> CategoryRules.templateFor(OTHER, MeasureType.TONNAGE)).doesNotThrowAnyException();
        assertThatCode(() -> CategoryRules.templateFor(OTHER, MeasureType.QUANTITY)).doesNotThrowAnyException();

        assertCode(() -> CategoryRules.templateFor(CONSTRUCTION, MeasureType.QUANTITY),
                CategoryErrorCode.TEMPLATE_NOT_USABLE);
        assertCode(() -> CategoryRules.templateFor(SECTION, MeasureType.QUANTITY),
                CategoryErrorCode.TEMPLATE_NOT_USABLE);
    }

    @Test
    void 标准数量单位_按数量的必须有_按吨位的不能有() {
        assertThat(CategoryRules.quantityUnit(MeasureType.QUANTITY, " 个 ")).isEqualTo("个");
        assertThat(CategoryRules.quantityUnit(MeasureType.TONNAGE, null)).isNull();
        assertThat(CategoryRules.quantityUnit(MeasureType.TONNAGE, "  ")).isNull();

        assertCode(() -> CategoryRules.quantityUnit(MeasureType.QUANTITY, null), CategoryErrorCode.MEASURE_RULE_VIOLATED);
        assertCode(() -> CategoryRules.quantityUnit(MeasureType.QUANTITY, " "), CategoryErrorCode.MEASURE_RULE_VIOLATED);
        assertCode(() -> CategoryRules.quantityUnit(MeasureType.TONNAGE, "个"), CategoryErrorCode.MEASURE_RULE_VIOLATED);
        assertCode(() -> CategoryRules.quantityUnit(MeasureType.QUANTITY, "个".repeat(9)),
                CategoryErrorCode.CHANGE_INVALID);
        assertCode(() -> CategoryRules.quantityUnit(MeasureType.QUANTITY, "千 个"), CategoryErrorCode.CHANGE_INVALID);
    }

    @Test
    void 换算关系_收拾好并按单位排序() {
        List<UnitConversion> result = CategoryRules.conversions(MeasureType.QUANTITY, "个",
                List.of(new UnitConversion(" 枚 ", new BigDecimal("1.000")), new UnitConversion("只", BigDecimal.ONE),
                        new UnitConversion("箱", new BigDecimal("100"))));

        assertThat(result).extracting(UnitConversion::uploadUnit).containsExactly("只", "枚", "箱");
        assertThat(result.get(1).factor()).isEqualByComparingTo("1");
        assertThat(CategoryRules.conversions(MeasureType.QUANTITY, "个", null)).isEmpty();
        assertThat(CategoryRules.conversions(MeasureType.TONNAGE, null, List.of())).isEmpty();
    }

    @Test
    void 换算关系_不允许的写法() {
        UnitConversion ok = new UnitConversion("只", BigDecimal.ONE);

        assertCode(() -> CategoryRules.conversions(MeasureType.TONNAGE, null, List.of(ok)),
                CategoryErrorCode.MEASURE_RULE_VIOLATED);
        assertCode(() -> CategoryRules.conversions(MeasureType.QUANTITY, "只", List.of(ok)),
                CategoryErrorCode.MEASURE_RULE_VIOLATED);
        assertCode(() -> CategoryRules.conversions(MeasureType.QUANTITY, "个",
                List.of(ok, new UnitConversion(" 只", BigDecimal.TEN))), CategoryErrorCode.MEASURE_RULE_VIOLATED);
        for (BigDecimal bad : new BigDecimal[] {null, BigDecimal.ZERO, new BigDecimal("-1"),
                new BigDecimal("0.0000001"), new BigDecimal("1000000.1")}) {
            assertCode(() -> CategoryRules.conversions(MeasureType.QUANTITY, "个",
                    List.of(new UnitConversion("只", bad))), CategoryErrorCode.CHANGE_INVALID);
        }
        assertCode(() -> CategoryRules.conversions(MeasureType.QUANTITY, "个",
                List.of(new UnitConversion(" ", BigDecimal.ONE))), CategoryErrorCode.CHANGE_INVALID);
        List<UnitConversion> withNull = new ArrayList<>();
        withNull.add(null);
        assertCode(() -> CategoryRules.conversions(MeasureType.QUANTITY, "个", withNull),
                CategoryErrorCode.CHANGE_INVALID);
        List<UnitConversion> tooMany = new ArrayList<>();
        for (int i = 0; i <= CategoryRules.MAX_CONVERSIONS; i++) {
            tooMany.add(new UnitConversion("单位" + i, BigDecimal.ONE));
        }
        assertCode(() -> CategoryRules.conversions(MeasureType.QUANTITY, "个", tooMany),
                CategoryErrorCode.CHANGE_INVALID);
    }

    @Test
    void 上传单位和标准单位比_相同_可换算_对不上_不适用() {
        Product quantity = product("个", false, 2);
        List<UnitConversion> conversions = List.of(new UnitConversion("箱", new BigDecimal("100")));

        assertThat(CategoryRules.matchUnit(quantity, conversions, " 个 "))
                .isEqualTo(new UnitMatch(UnitMatch.Kind.SAME, BigDecimal.ONE));
        assertThat(CategoryRules.matchUnit(quantity, conversions, "箱"))
                .isEqualTo(new UnitMatch(UnitMatch.Kind.CONVERTIBLE, new BigDecimal("100")));
        assertThat(CategoryRules.matchUnit(quantity, conversions, "套").kind()).isEqualTo(UnitMatch.Kind.MISMATCH);
        assertThat(CategoryRules.matchUnit(quantity, conversions, null).kind()).isEqualTo(UnitMatch.Kind.MISMATCH);
        assertThat(CategoryRules.matchUnit(product(null, false, 2), List.of(), "个").kind())
                .isEqualTo(UnitMatch.Kind.NOT_APPLICABLE);
    }

    // ---------------------------------------------------------------- 归口项、深度、第二维度、移动

    @Test
    void 归口项不能改() {
        assertThatCode(() -> CategoryRules.notLongTail(product(null, false, 2), "改名")).doesNotThrowAnyException();
        assertCode(() -> CategoryRules.notLongTail(product(null, true, 1), "改名"),
                CategoryErrorCode.LONG_TAIL_PROTECTED);
    }

    @Test
    void 标准化深度一次只升一级_不能降_不能跳_最高到5() {
        assertThat(CategoryRules.nextDepth(product(null, false, 2), 3)).isEqualTo(3);
        assertThat(CategoryRules.nextDepth(product(null, false, 4), 5)).isEqualTo(5);

        assertCode(() -> CategoryRules.nextDepth(product(null, false, 3), 2), CategoryErrorCode.DEPTH_STEP_INVALID);
        assertCode(() -> CategoryRules.nextDepth(product(null, false, 3), 3), CategoryErrorCode.DEPTH_STEP_INVALID);
        assertCode(() -> CategoryRules.nextDepth(product(null, false, 2), 4), CategoryErrorCode.DEPTH_STEP_INVALID);
        assertCode(() -> CategoryRules.nextDepth(product(null, false, 5), 6), CategoryErrorCode.DEPTH_STEP_INVALID);
    }

    @Test
    void 第二维度_只有型材模板能配_公斤段默认每米_负差段不带口径() {
        assertThat(CategoryRules.dim2(SECTION, new Dim2(Product.Dim2Type.KG, null)))
                .isEqualTo(new Dim2(Product.Dim2Type.KG, Product.KgBasis.PER_METER));
        assertThat(CategoryRules.dim2(SECTION, new Dim2(Product.Dim2Type.KG, Product.KgBasis.PER_PIECE)))
                .isEqualTo(new Dim2(Product.Dim2Type.KG, Product.KgBasis.PER_PIECE));
        assertThat(CategoryRules.dim2(SECTION, new Dim2(Product.Dim2Type.NEG_TOLERANCE, null)))
                .isEqualTo(new Dim2(Product.Dim2Type.NEG_TOLERANCE, null));

        assertCode(() -> CategoryRules.dim2(CONSTRUCTION, new Dim2(Product.Dim2Type.KG, null)),
                CategoryErrorCode.DIM2_NOT_APPLICABLE);
        assertCode(() -> CategoryRules.dim2(OTHER, new Dim2(Product.Dim2Type.NEG_TOLERANCE, null)),
                CategoryErrorCode.DIM2_NOT_APPLICABLE);
        assertCode(() -> CategoryRules.dim2(SECTION, new Dim2(null, null)), CategoryErrorCode.CHANGE_INVALID);
        assertCode(() -> CategoryRules.dim2(SECTION, new Dim2(Product.Dim2Type.NEG_TOLERANCE,
                Product.KgBasis.PER_METER)), CategoryErrorCode.CHANGE_INVALID);
    }

    @Test
    void 品名只能移到另一个启用的_计量类型相同的大类() {
        Category from = category(1, MeasureType.TONNAGE, CategoryStatus.ENABLED);
        Product p = product(null, false, 2);

        assertThatCode(() -> CategoryRules.movable(p, from, category(2, MeasureType.TONNAGE, CategoryStatus.ENABLED)))
                .doesNotThrowAnyException();

        assertCode(() -> CategoryRules.movable(p, from, from), CategoryErrorCode.PRODUCT_MOVE_NOT_ALLOWED);
        assertCode(() -> CategoryRules.movable(p, from, category(2, MeasureType.TONNAGE, CategoryStatus.DISABLED)),
                CategoryErrorCode.PRODUCT_MOVE_NOT_ALLOWED);
        assertCode(() -> CategoryRules.movable(p, from, category(2, MeasureType.QUANTITY, CategoryStatus.ENABLED)),
                CategoryErrorCode.PRODUCT_MOVE_NOT_ALLOWED);
        assertCode(() -> CategoryRules.movable(product(null, true, 1), from,
                category(2, MeasureType.TONNAGE, CategoryStatus.ENABLED)), CategoryErrorCode.LONG_TAIL_PROTECTED);
    }

    // ---------------------------------------------------------------- 兼容性规则

    @Test
    void 兼容性规则_收拾好并按牌号判定排序() {
        List<CompatSpec> result = CategoryRules.compatRules(List.of(
                new CompatSpec("HRB500E", Verdict.LEGAL, "  ", Handling.NONE),
                new CompatSpec(" HRB400E ", Verdict.ILLEGAL, null, Handling.TO_MAPPING_QUEUE),
                new CompatSpec("HRB400E", Verdict.LEGAL, " Φ6 至 Φ50 ", Handling.NONE)));

        assertThat(result).containsExactly(
                new CompatSpec("HRB400E", Verdict.LEGAL, "Φ6 至 Φ50", Handling.NONE),
                new CompatSpec("HRB400E", Verdict.ILLEGAL, null, Handling.TO_MAPPING_QUEUE),
                new CompatSpec("HRB500E", Verdict.LEGAL, null, Handling.NONE));
        assertThat(CategoryRules.compatRules(null)).isEmpty();
    }

    @Test
    void 兼容性规则_合法组合不带处理方式_不合法组合必须带() {
        assertCode(() -> CategoryRules.compatRules(List.of(new CompatSpec("Q235B", Verdict.LEGAL, null,
                Handling.FAIL_ROW))), CategoryErrorCode.COMPAT_RULE_INVALID);
        assertCode(() -> CategoryRules.compatRules(List.of(new CompatSpec("Q235B", Verdict.ILLEGAL, null,
                Handling.NONE))), CategoryErrorCode.COMPAT_RULE_INVALID);
    }

    @Test
    void 兼容性规则_同一个牌号最多一条合法一条不合法() {
        assertCode(() -> CategoryRules.compatRules(List.of(new CompatSpec("Q235B", Verdict.LEGAL, null, Handling.NONE),
                new CompatSpec(" Q235B", Verdict.LEGAL, "别的范围", Handling.NONE))),
                CategoryErrorCode.COMPAT_RULE_INVALID);
        assertCode(() -> CategoryRules.compatRules(List.of(
                new CompatSpec("Q235B", Verdict.ILLEGAL, null, Handling.FAIL_ROW),
                new CompatSpec("Q235B", Verdict.ILLEGAL, null, Handling.TO_MAPPING_QUEUE))),
                CategoryErrorCode.COMPAT_RULE_INVALID);
    }

    @Test
    void 兼容性规则_写法不对() {
        assertCode(() -> CategoryRules.compatRules(List.of(new CompatSpec(" ", Verdict.LEGAL, null, Handling.NONE))),
                CategoryErrorCode.CHANGE_INVALID);
        assertCode(() -> CategoryRules.compatRules(List.of(new CompatSpec("Q".repeat(65), Verdict.LEGAL, null,
                Handling.NONE))), CategoryErrorCode.CHANGE_INVALID);
        assertCode(() -> CategoryRules.compatRules(List.of(new CompatSpec("Q235B", null, null, Handling.NONE))),
                CategoryErrorCode.CHANGE_INVALID);
        assertCode(() -> CategoryRules.compatRules(List.of(new CompatSpec("Q235B", Verdict.LEGAL, null, null))),
                CategoryErrorCode.CHANGE_INVALID);
        assertCode(() -> CategoryRules.compatRules(List.of(new CompatSpec("Q235B", Verdict.LEGAL, "范".repeat(201),
                Handling.NONE))), CategoryErrorCode.CHANGE_INVALID);
        List<CompatSpec> tooMany = new ArrayList<>();
        for (int i = 0; i <= CategoryRules.MAX_COMPAT_RULES; i++) {
            tooMany.add(new CompatSpec("M" + i, Verdict.LEGAL, null, Handling.NONE));
        }
        assertCode(() -> CategoryRules.compatRules(tooMany), CategoryErrorCode.CHANGE_INVALID);
    }

    @Test
    void 兼容性判定_有合法规则就合法_只有不合法就不合法_都没有是没有规则() {
        CompatRule legal = new CompatRule(1, 100, "HRB400E", Verdict.LEGAL, "Φ6 至 Φ50", Handling.NONE);
        CompatRule outOfRange = new CompatRule(2, 100, "HRB400E", Verdict.ILLEGAL, null, Handling.TO_MAPPING_QUEUE);
        CompatRule illegal = new CompatRule(3, 100, "Q235B", Verdict.ILLEGAL, null, Handling.FAIL_ROW);

        assertThat(CategoryRules.checkCompat(List.of(legal)))
                .isEqualTo(new CompatCheck(CompatCheck.Result.LEGAL, Handling.NONE, "Φ6 至 Φ50"));
        assertThat(CategoryRules.checkCompat(List.of(outOfRange, legal)))
                .isEqualTo(new CompatCheck(CompatCheck.Result.LEGAL, Handling.TO_MAPPING_QUEUE, "Φ6 至 Φ50"));
        assertThat(CategoryRules.checkCompat(List.of(illegal)))
                .isEqualTo(new CompatCheck(CompatCheck.Result.ILLEGAL, Handling.FAIL_ROW, null));
        assertThat(CategoryRules.checkCompat(List.of()))
                .isEqualTo(new CompatCheck(CompatCheck.Result.NO_RULE, Handling.NONE, null));
    }

    // ---------------------------------------------------------------- 变更的依据

    @Test
    void 变更的依据_单号_提交人_原因都要有() {
        assertThatCode(() -> new ChangeContext("MC-1", 1, "张三", "原因", null)).doesNotThrowAnyException();
        assertThatThrownBy(() -> new ChangeContext(" ", 1, "张三", "原因", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChangeContext("MC-1", 1, null, "原因", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChangeContext("MC-1", 1, "张三", "", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 大类的事实_启用且在受理范围内才算可用() {
        Category enabled = category(1, MeasureType.TONNAGE, CategoryStatus.ENABLED);
        Category disabled = category(2, MeasureType.TONNAGE, CategoryStatus.DISABLED);
        Category notAccepted = new Category(3, "C3", "大类3", false, MeasureType.QUANTITY, false, 4, 3,
                CategoryStatus.ENABLED, 0);

        assertThat(CategoryDirectory.CategoryFacts.of(enabled).usable()).isTrue();
        assertThat(CategoryDirectory.CategoryFacts.of(disabled).usable()).isFalse();
        assertThat(CategoryDirectory.CategoryFacts.of(notAccepted).usable()).isFalse();
        assertThat(CategoryDirectory.CategoryFacts.of(notAccepted).steel()).isFalse();
    }
}
