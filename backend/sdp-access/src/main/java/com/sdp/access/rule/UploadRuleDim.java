package com.sdp.access.rule;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 上传条件能用的维度（DN-21 的核心维度、DN-113 的品类统计维度）。
 *
 * <p>{@link #apiName()} 是开放接口“生效规则拉取”里 dim 的写法：原型的返回示例给了 category、warehouse、bizDate、mill、lineWeight，
 * 规格类的维度用上传报文里 specAttrs 的同名字段（diameter、thickness、width、wallThickness、negTolerancePct、unitWeightKg），
 * 其余的是照同样的写法起的〔开发设计〕。
 *
 * <p>规格类的六个维度各属于一个统计维度模板：条件只对这个模板的品名生效，别的品名不受它影响（原型“添加条件”弹窗的说明）。
 * DN-21 的“规格范围”就是其中建材的直径、板材的厚度和宽度三个；DN-113 加的是管材的壁厚、型材的负差和公斤数，
 * 板材的厚度、宽度和“规格范围”里的是同一个条件。
 *
 * <p>没有做的：按 ERP 内部编码排除（DN-23，P1 二期）。
 */
public enum UploadRuleDim {

    CATEGORY("category", "大类", Kind.VALUES, List.of(UploadRuleOp.IN)),
    PRODUCT("product", "品名", Kind.VALUES, List.of(UploadRuleOp.IN)),
    MATERIAL("material", "材质", Kind.VALUES, List.of(UploadRuleOp.IN)),
    MILL("mill", "品牌", Kind.VALUES, List.of(UploadRuleOp.IN)),
    WAREHOUSE("warehouse", "仓库", Kind.VALUES, List.of(UploadRuleOp.IN)),
    WAREHOUSE_REGION("warehouseRegion", "仓库所在地", Kind.REGIONS, List.of(UploadRuleOp.IN)),
    DEST_REGION("destRegion", "流向地", Kind.REGIONS, List.of(UploadRuleOp.IN)),
    CUSTOMER_TYPE("customerType", "客户类型", Kind.VALUES, List.of(UploadRuleOp.IN)),
    BIZ_DATE_FROM("bizDate", "业务日期", Kind.DATE, List.of(UploadRuleOp.GTE)),
    LINE_WEIGHT("lineWeight", "单笔吨位", Kind.THRESHOLD, List.of(UploadRuleOp.GT, UploadRuleOp.LT)),
    LINE_QUANTITY("lineQuantity", "单笔数量", Kind.THRESHOLD, List.of(UploadRuleOp.GT, UploadRuleOp.LT)),
    MEASURE_TYPE("measureType", "计量类型", Kind.VALUES, List.of(UploadRuleOp.IN)),
    DIAMETER("diameter", "直径", Kind.RANGE, List.of(UploadRuleOp.BETWEEN)),
    THICKNESS("thickness", "厚度", Kind.RANGE, List.of(UploadRuleOp.BETWEEN)),
    WIDTH("width", "宽度", Kind.RANGE, List.of(UploadRuleOp.BETWEEN)),
    WALL_THICKNESS("wallThickness", "壁厚", Kind.RANGE, List.of(UploadRuleOp.BETWEEN)),
    NEG_TOLERANCE_PCT("negTolerancePct", "负差", Kind.RANGE, List.of(UploadRuleOp.BETWEEN)),
    UNIT_WEIGHT_KG("unitWeightKg", "公斤数", Kind.RANGE, List.of(UploadRuleOp.BETWEEN));

    /** 取值是什么样的。 */
    public enum Kind {
        /** 一组编码，行上的值在里面就算符合。 */
        VALUES,
        /** 一组 6 位行政区划代码，行上的地区是它或者在它下面就算符合。 */
        REGIONS,
        /** 一个日期。 */
        DATE,
        /** 一个数，比大小。 */
        THRESHOLD,
        /** 两个数：下限含、上限不含。 */
        RANGE
    }

    /** 计量类型维度的两个取值，和统计维度模板字典里 measureType 的写法一样。 */
    public static final String MEASURE_TONNAGE = "TONNAGE";
    public static final String MEASURE_QUANTITY = "QUANTITY";

    /** 客户类型的取值，照原型“接口文档”页的枚举表（上传报文里 customerType 的写法）。 */
    public static final List<String> CUSTOMER_TYPES = List.of("终端", "贸易商");

    private static final Set<UploadRuleDim> SALES_ONLY = Set.of(DEST_REGION, CUSTOMER_TYPE, LINE_WEIGHT,
            LINE_QUANTITY);

    private final String apiName;
    private final String label;
    private final Kind kind;
    private final List<UploadRuleOp> ops;

    UploadRuleDim(String apiName, String label, Kind kind, List<UploadRuleOp> ops) {
        this.apiName = apiName;
        this.label = label;
        this.kind = kind;
        this.ops = ops;
    }

    public String apiName() {
        return apiName;
    }

    /** 自然语言里这个维度叫什么（原型条件列表里的写法）。 */
    public String label() {
        return label;
    }

    public Kind kind() {
        return kind;
    }

    public List<UploadRuleOp> ops() {
        return ops;
    }

    /** 这种数据类型的规则能不能用这个维度：流向地、客户类型、单笔吨位和数量只属于销售单据，库存规则没有（原型）。 */
    public boolean availableFor(UploadRuleDataType dataType) {
        return dataType == UploadRuleDataType.SALES || !SALES_ONLY.contains(this);
    }

    /** 能做哪几种条件：业务日期起点只能是白名单（“只上传某日之后的数据”，DN-21），别的两种都行。 */
    public List<UploadRuleMode> modes() {
        return this == BIZ_DATE_FROM ? List.of(UploadRuleMode.INCLUDE)
                : List.of(UploadRuleMode.INCLUDE, UploadRuleMode.EXCLUDE);
    }

    /**
     * 销售数据按日汇总上传时，这个条件是不是只能在 ERP 端执行（DN-83）：日汇总记录是多张单据汇总出来的，
     * 没有单笔吨位、单笔数量，平台入口没法再过滤一次。行级模式和库存数据下所有条件都是两头执行。
     */
    public boolean erpOnlyInDailySummary() {
        return this == LINE_WEIGHT || this == LINE_QUANTITY;
    }

    /** 取值是不是主数据里的东西（大类、品名、材质、品牌、地区）：是的话保存前由 {@link UploadRuleValueLookup} 核对。 */
    public boolean inMasterData() {
        return switch (this) {
            case CATEGORY, PRODUCT, MATERIAL, MILL, WAREHOUSE_REGION, DEST_REGION -> true;
            default -> false;
        };
    }

    /** 是不是只和钢材有关：按品类的规格条件、单笔吨位。只经营非钢材的企业的页面上没有这些（US-D04 第 4 条）。 */
    public boolean steelOnly() {
        return template() != null || this == LINE_WEIGHT;
    }

    /** 规格类的维度属于哪个统计维度模板（主数据的模板编码）；别的维度为 null。 */
    public String template() {
        return switch (this) {
            case DIAMETER -> "CONSTRUCTION";
            case THICKNESS, WIDTH -> "PLATE";
            case WALL_THICKNESS -> "PIPE";
            case NEG_TOLERANCE_PCT, UNIT_WEIGHT_KG -> "SECTION";
            default -> null;
        };
    }

    /** 型材的第二维度按品名固定：负差范围只对配置为负差段的品名生效，公斤数范围只对配置为公斤段的品名生效；别的维度为 null。 */
    public String secondDim() {
        return switch (this) {
            case NEG_TOLERANCE_PCT -> "NEG_BAND";
            case UNIT_WEIGHT_KG -> "KG_BAND";
            default -> null;
        };
    }

    /** 数值的单位，自然语言里用；没有单位的为 null。 */
    public String unit() {
        return switch (this) {
            case LINE_WEIGHT -> "吨";
            case DIAMETER, THICKNESS, WIDTH, WALL_THICKNESS -> "mm";
            case NEG_TOLERANCE_PCT -> "%";
            case UNIT_WEIGHT_KG -> "kg/m";
            default -> null;
        };
    }

    public static Optional<UploadRuleDim> ofApiName(String apiName) {
        return Arrays.stream(values()).filter(dim -> dim.apiName.equals(apiName)).findFirst();
    }
}
