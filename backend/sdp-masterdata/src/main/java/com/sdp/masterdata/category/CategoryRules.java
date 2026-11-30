package com.sdp.masterdata.category;

import com.sdp.common.error.BizException;
import com.sdp.masterdata.category.CategoryChange.CompatSpec;
import com.sdp.masterdata.category.CategoryDirectory.CompatCheck;
import com.sdp.masterdata.category.CategoryDirectory.UnitMatch;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 品类树的规则，都是不碰数据库的纯函数：给它现在的数据和想改成什么，不合规则就抛出带错误码的异常。
 * {@link CategoryChangeService} 校验和生效时用的是同一套。
 *
 * <p>规则和出处（没有写出处的是〔自行决定〕，在 backend/README.md“品类树、品名与计量”里逐条列了）：
 * <ul>
 *   <li>大类编码：大写字母开头，大写字母、数字、下划线，不超过 32 位（和别的线的约定）；</li>
 *   <li>品名不超过 20 个字、全平台不重名（PG-O07“新增标准品名”）；大类名称也按 20 个字；</li>
 *   <li>钢材只能按吨位；计量类型建好以后不能改（MD-18）；</li>
 *   <li>前四个模板只用于吨位，按数量计量的品名只能归“其他”模板（需求 10.5、原型的模板表）；</li>
 *   <li>按数量计量的品名要有一个标准数量单位，按吨位的不能有（MD-22）；
 *       上传单位和标准单位不同、又没有换算关系的拒收（MD-22）；</li>
 *   <li>每个大类有且只有一个“其他品名”归口，只参与大类级聚合（MD-15）：它的深度固定是 1，
 *       不能改名、停用、移动、改模板、配规则；</li>
 *   <li>标准化深度 1 到 5（需求 10.4）；新品名从 2 起（上线必须到品名级）；一次只升一级，不能降（原型只有“提升”）；</li>
 *   <li>型材的第二维度按品名固定用公斤段或负差段之一（已确认，2026-11-25），只有归属型材模板的品名能配；
 *       公斤段要有公斤数口径，默认每米；</li>
 *   <li>品名只能移到另一个启用的、计量类型相同的大类（计量类型不能改的推论）；</li>
 *   <li>兼容性规则（MD-13）：合法组合不带处理方式，不合法组合必须带；同一个牌号最多一条合法、一条不合法。</li>
 * </ul>
 */
public final class CategoryRules {

    public static final String LONG_TAIL_NAME = "其他品名";
    public static final int MAX_NAME_LENGTH = 20;
    public static final int MAX_UNIT_LENGTH = 8;
    public static final int MAX_CONVERSIONS = 20;
    public static final int MAX_COMPAT_RULES = 500;
    public static final int MAX_MATERIAL_CODE_LENGTH = 64;
    public static final int MAX_SPEC_RANGE_LENGTH = 200;
    /** 归口项固定的深度：只到大类。 */
    public static final int LONG_TAIL_DEPTH = 1;
    /** 新品名的深度：品名级。 */
    public static final int INITIAL_DEPTH = 2;
    public static final int MAX_DEPTH = 5;

    private static final Pattern CATEGORY_CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,31}");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final BigDecimal MAX_FACTOR = new BigDecimal("1000000");

    private CategoryRules() {
    }

    // ---------------------------------------------------------------- 写法

    /** 去掉前后的空白，中间连续的空白收成一个空格；null 当空串。 */
    public static String clean(String raw) {
        return raw == null ? "" : WHITESPACE.matcher(raw.strip()).replaceAll(" ");
    }

    public static boolean isCategoryCode(String code) {
        return code != null && CATEGORY_CODE.matcher(code).matches();
    }

    public static String categoryCode(String raw) {
        if (!isCategoryCode(raw)) {
            throw invalid("大类编码要以大写字母开头，只用大写字母、数字、下划线，不超过三十二位");
        }
        return raw;
    }

    public static String categoryName(String raw) {
        String name = clean(raw);
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            throw invalid("大类名称不能为空，不超过二十个字");
        }
        return name;
    }

    /** 品名：不能为空，不超过 20 个字，不能叫“其他品名”（那是归口项），不能以“#”开头（归口项判重的键用它开头）。 */
    public static String productName(String raw) {
        String name = clean(raw);
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH || name.startsWith("#")) {
            throw invalid("品名不能为空，不超过二十个字，不能以井号开头");
        }
        if (LONG_TAIL_NAME.equals(name)) {
            throw new BizException(CategoryErrorCode.LONG_TAIL_PROTECTED,
                    "“其他品名”是每个大类的归口项，不能再建一个，也不能把别的品名改成这个名字");
        }
        return name;
    }

    public static int targetDepth(int depth) {
        if (depth < INITIAL_DEPTH || depth > MAX_DEPTH) {
            throw invalid("目标深度要在品名级到单规格之间");
        }
        return depth;
    }

    public static int sortNo(int sortNo) {
        if (sortNo < 0 || sortNo > 1_000_000) {
            throw invalid("排序号不能是负数，也不能太大");
        }
        return sortNo;
    }

    // ---------------------------------------------------------------- 计量

    /** 钢材只能按吨位（MD-18、需求 10.5）。 */
    public static void measure(boolean steel, MeasureType measureType) {
        if (measureType == null) {
            throw invalid("要写明计量类型");
        }
        if (steel && measureType != MeasureType.TONNAGE) {
            throw new BizException(CategoryErrorCode.MEASURE_RULE_VIOLATED, "钢材大类只能按吨位计量");
        }
    }

    /** 前四个模板只用于吨位；按数量计量的品名只能归“其他”模板。 */
    public static void templateFor(DimensionTemplate template, MeasureType measureType) {
        if (measureType == MeasureType.QUANTITY && !template.allowsQuantity()) {
            throw new BizException(CategoryErrorCode.TEMPLATE_NOT_USABLE,
                    "“" + template.name() + "”模板只用于按吨位计量的品名");
        }
    }

    /**
     * 标准数量单位（MD-22）：按数量计量的品名必须有，按吨位的不能有。
     *
     * @return 收拾好的单位；按吨位时是 null
     */
    public static String quantityUnit(MeasureType measureType, String raw) {
        String unit = clean(raw);
        if (measureType == MeasureType.TONNAGE) {
            if (!unit.isEmpty()) {
                throw new BizException(CategoryErrorCode.MEASURE_RULE_VIOLATED, "按吨位计量的品名不设数量单位，吨位和数量不互相换算");
            }
            return null;
        }
        if (unit.isEmpty()) {
            throw new BizException(CategoryErrorCode.MEASURE_RULE_VIOLATED, "按数量计量的品名要有一个标准数量单位");
        }
        return unit(unit);
    }

    /**
     * 可换算的上传单位（MD-22）：只有按数量计量的品名有；上传单位不能就是标准单位，不能重复；换算比例大于 0。
     *
     * @return 收拾好的换算关系，按单位的写法排序
     */
    public static List<UnitConversion> conversions(MeasureType measureType, String standardUnit,
            List<UnitConversion> raw) {
        List<UnitConversion> given = raw == null ? List.of() : raw;
        if (given.isEmpty()) {
            return List.of();
        }
        if (measureType == MeasureType.TONNAGE) {
            throw new BizException(CategoryErrorCode.MEASURE_RULE_VIOLATED, "按吨位计量的品名没有数量单位的换算");
        }
        if (given.size() > MAX_CONVERSIONS) {
            throw invalid("可换算的上传单位太多");
        }
        Set<String> seen = new HashSet<>();
        List<UnitConversion> result = new ArrayList<>(given.size());
        for (UnitConversion c : given) {
            if (c == null) {
                throw invalid("换算关系要填写上传单位和换算比例");
            }
            String unit = unit(clean(c.uploadUnit()));
            BigDecimal factor = c.factor();
            if (factor == null || factor.signum() <= 0 || factor.compareTo(MAX_FACTOR) > 0
                    || factor.stripTrailingZeros().scale() > 6) {
                throw invalid("换算比例要大于零，小数不超过六位");
            }
            if (unit.equals(standardUnit)) {
                throw new BizException(CategoryErrorCode.MEASURE_RULE_VIOLATED, "可换算的上传单位不能就是标准数量单位");
            }
            if (!seen.add(unit)) {
                throw new BizException(CategoryErrorCode.MEASURE_RULE_VIOLATED, "同一个上传单位只能有一个换算比例");
            }
            result.add(new UnitConversion(unit, factor.stripTrailingZeros()));
        }
        result.sort(Comparator.comparing(UnitConversion::uploadUnit));
        return result;
    }

    private static String unit(String unit) {
        if (unit.isEmpty() || unit.length() > MAX_UNIT_LENGTH || unit.contains(" ")) {
            throw invalid("数量单位不能为空，不超过八个字，中间不带空格");
        }
        return unit;
    }

    /**
     * 上传的数量单位和标准数量单位比（MD-22）。
     *
     * @param product     品名
     * @param conversions 这个品名可换算的上传单位
     * @param uploadUnit  上传时的单位写法
     */
    public static UnitMatch matchUnit(Product product, List<UnitConversion> conversions, String uploadUnit) {
        if (product.quantityUnit() == null) {
            return new UnitMatch(UnitMatch.Kind.NOT_APPLICABLE, null);
        }
        String unit = clean(uploadUnit);
        if (unit.equals(product.quantityUnit())) {
            return new UnitMatch(UnitMatch.Kind.SAME, BigDecimal.ONE);
        }
        for (UnitConversion c : conversions) {
            if (c.uploadUnit().equals(unit)) {
                return new UnitMatch(UnitMatch.Kind.CONVERTIBLE, c.factor());
            }
        }
        return new UnitMatch(UnitMatch.Kind.MISMATCH, null);
    }

    // ---------------------------------------------------------------- 归口项、深度、第二维度、移动

    /** 归口项不能这样改（MD-15）。 */
    public static void notLongTail(Product product, String what) {
        if (product.longTail()) {
            throw new BizException(CategoryErrorCode.LONG_TAIL_PROTECTED, "“其他品名”归口不能" + what);
        }
    }

    /** 标准化深度一次只能提升一级，不能降低，最高到单规格。 */
    public static int nextDepth(Product product, int requested) {
        if (requested != product.depth() + 1 || requested > MAX_DEPTH) {
            throw new BizException(CategoryErrorCode.DEPTH_STEP_INVALID);
        }
        return requested;
    }

    /**
     * 型材的第二维度：只有归属型材模板的品名能配；公斤段的口径没给时按每米重量，负差段不带口径。
     *
     * @return 收拾好的配置
     */
    public static CategoryChange.Dim2 dim2(DimensionTemplate template, CategoryChange.Dim2 requested) {
        if (!template.section()) {
            throw new BizException(CategoryErrorCode.DIM2_NOT_APPLICABLE);
        }
        if (requested.type() == null) {
            throw invalid("要写明第二维度用公斤段还是负差段");
        }
        if (requested.type() == Product.Dim2Type.KG) {
            return new CategoryChange.Dim2(Product.Dim2Type.KG,
                    requested.basis() == null ? Product.KgBasis.PER_METER : requested.basis());
        }
        if (requested.basis() != null) {
            throw invalid("负差段没有公斤数口径");
        }
        return requested;
    }

    /** 品名只能移到另一个启用的、计量类型相同的大类；归口项不能移。 */
    public static void movable(Product product, Category from, Category to) {
        notLongTail(product, "移到别的大类");
        if (to.categoryId() == from.categoryId()) {
            throw new BizException(CategoryErrorCode.PRODUCT_MOVE_NOT_ALLOWED, "品名已经在这个大类里");
        }
        if (!to.enabled()) {
            throw new BizException(CategoryErrorCode.PRODUCT_MOVE_NOT_ALLOWED, "目标大类已经停用");
        }
        if (to.measureType() != from.measureType()) {
            throw new BizException(CategoryErrorCode.PRODUCT_MOVE_NOT_ALLOWED,
                    "目标大类的计量类型不一样。计量类型不能改，要改须新建品名并迁移映射");
        }
    }

    // ---------------------------------------------------------------- 兼容性规则

    /**
     * 要保存的兼容性规则（MD-13）：牌号不能为空；合法组合不带处理方式，不合法组合必须带；
     * 同一个牌号最多一条合法、一条不合法。
     *
     * @return 收拾好的规则，按牌号、判定排序
     */
    public static List<CompatSpec> compatRules(List<CompatSpec> raw) {
        List<CompatSpec> given = raw == null ? List.of() : raw;
        if (given.size() > MAX_COMPAT_RULES) {
            throw invalid("兼容性规则太多");
        }
        Set<String> seen = new HashSet<>();
        List<CompatSpec> result = new ArrayList<>(given.size());
        for (CompatSpec spec : given) {
            if (spec == null || spec.verdict() == null || spec.handling() == null) {
                throw invalid("兼容性规则要写明牌号、判定和处理方式");
            }
            String material = clean(spec.materialCode());
            if (material.isEmpty() || material.length() > MAX_MATERIAL_CODE_LENGTH) {
                throw invalid("材质牌号不能为空，不能太长");
            }
            String range = clean(spec.specRange());
            if (range.length() > MAX_SPEC_RANGE_LENGTH) {
                throw invalid("规格取值范围的说明太长");
            }
            boolean legal = spec.verdict() == CompatRule.Verdict.LEGAL;
            if (legal != (spec.handling() == CompatRule.Handling.NONE)) {
                throw new BizException(CategoryErrorCode.COMPAT_RULE_INVALID,
                        "“" + material + "”：合法组合不带处理方式，不合法组合要写明怎么处理");
            }
            if (!seen.add(material + "\n" + spec.verdict())) {
                throw new BizException(CategoryErrorCode.COMPAT_RULE_INVALID,
                        "“" + material + "”：同一个牌号最多一条合法组合、一条不合法组合");
            }
            result.add(new CompatSpec(material, spec.verdict(), range.isEmpty() ? null : range, spec.handling()));
        }
        result.sort(Comparator.comparing(CompatSpec::materialCode).thenComparing(CompatSpec::verdict));
        return result;
    }

    /**
     * 按一个品名配一个牌号的规则下结论：有合法组合的规则就是合法（那条不合法的说的是超出规格范围时怎么处理）；
     * 只有不合法的就是不合法；一条都没有就是“没有规则说到”。
     */
    public static CompatCheck checkCompat(List<CompatRule> rulesOfMaterial) {
        CompatRule legal = null;
        CompatRule illegal = null;
        for (CompatRule rule : rulesOfMaterial) {
            if (rule.verdict() == CompatRule.Verdict.LEGAL) {
                legal = rule;
            } else {
                illegal = rule;
            }
        }
        if (legal != null) {
            return new CompatCheck(CompatCheck.Result.LEGAL,
                    illegal == null ? CompatRule.Handling.NONE : illegal.handling(), legal.specRange());
        }
        if (illegal != null) {
            return new CompatCheck(CompatCheck.Result.ILLEGAL, illegal.handling(), null);
        }
        return new CompatCheck(CompatCheck.Result.NO_RULE, CompatRule.Handling.NONE, null);
    }

    private static BizException invalid(String detail) {
        return new BizException(CategoryErrorCode.CHANGE_INVALID, CategoryErrorCode.CHANGE_INVALID.message() + "：" + detail);
    }
}
