package com.sdp.masterdata.dict;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.List;

/**
 * 九种字典各自的条目。字段名就是下发给 ERP 的键名（原型“接口文档”页的 {@code GET /dicts/{type}}，
 * 需求 12.8“字典接口新增的类型”；原型和需求没有写到的键名是开发时起的，登记在 backend/README.md“字典接口与缓存”）。
 *
 * <p>改这里任何一个记录的字段，都要把 {@link DictJson#FORMAT_REVISION} 加一：Redis 里按旧结构存的内容不能再被读出来用。
 * 有测试盯着这件事。
 *
 * <p>各种字典的内容只取“这种字典的版本号会跟着变”的数据（哪种变更涨哪种版本号见
 * {@link com.sdp.masterdata.change.ChangeOpKind}），所以品名改归别的大类只涨品类字典的版本号，
 * 别的几种字典的条目里就不带大类。
 */
public final class DictItems {

    private DictItems() {
    }

    /** 品类字典的一条：一个启用的、在受理范围内的大类和它下面启用的品名。 */
    public record CategoryItem(String code, String name, List<ProductRef> products) {
    }

    /** 品名。品名没有另外的编码，code 就是品名标识的文字。 */
    public record ProductRef(String code, String name) {
    }

    /** 材质字典的一条：一个启用的标准牌号。 */
    public record MaterialItem(String code, String steelFamily, String standard, List<String> aliases) {
    }

    /**
     * 生产厂家字典的一条：一个启用的品牌，带它所属的生产厂家。上传的 millName 归到的是品牌，所以按品牌给。
     *
     * @param noBrand  是不是标准值“无品牌”，它没有所属的生产厂家
     * @param millCode 所属生产厂家的标识；“无品牌”为 null
     */
    public record MillItem(String code, String name, boolean noBrand, String millCode, String millName,
                           String groupName, List<String> categoryCodes, List<BrandAliasItem> aliases) {
    }

    /** 品牌的别名只在一个大类里匹配。 */
    public record BrandAliasItem(String categoryCode, String alias) {
    }

    /**
     * 地区字典的一条。
     *
     * @param level      1 省级，2 地级，3 县级
     * @param parentCode 上级的代码；省级为 null
     */
    public record RegionItem(String code, String name, int level, String parentCode) {
    }

    /** 枚举字典的一条：一个上传字段可以填哪些值。 */
    public record EnumItem(String field, List<EnumValue> values) {
    }

    public record EnumValue(String value, String label) {
    }

    /**
     * 统计维度模板字典的一条：一个启用的品名归哪个模板、有哪些维度、按什么计量。
     *
     * @param measureType     TONNAGE 按吨位，QUANTITY 按数量
     * @param secondDim       型材品名的第二维度：KG_BAND 公斤段，NEG_BAND 负差段；没有配置或不是型材为 null
     * @param unitWeightBasis 公斤数的口径：PER_METER 每米重量，PER_PIECE 单支重量；第二维度不是公斤段为 null
     */
    public record ProductTemplateItem(String productCode, String productName, String template, String templateName,
                                      String measureType, List<TemplateDimItem> dims, String secondDim,
                                      String unitWeightBasis) {
    }

    /**
     * @param apiField     上传时 specAttrs 里用的字段名
     * @param valueKind    DISCRETE 离散，CONTINUOUS 连续
     * @param discloseMode 这个品名的这个维度对上游怎么披露：BANDED 分段，ACTUAL 按实际取值
     */
    public record TemplateDimItem(int seq, String code, String name, String apiField, String valueKind,
                                  String unit, boolean required, String discloseMode) {
    }

    /**
     * 分段字典的一条：一个品名一个维度现行的那一版分段。
     *
     * @param kind          CUT 按数值的分段点，GROUP 把规格逐个归到段，RATIO 按“实际单重 ÷ 理论单重”的比值
     * @param schemeVersion 这个品名这个维度的分段是第几版
     * @param effectiveDate 这一版的生效日期，yyyy-MM-dd
     */
    public record BandSchemeItem(String productCode, String dimCode, String apiField, String kind,
                                 int schemeVersion, String effectiveDate, List<BandItem> bands) {
    }

    /**
     * @param lower 下界（含）；开口的首段、按规格归组的段为 null
     * @param upper 上界（不含）；开口的末段、按规格归组的段为 null
     * @param specs 按规格归组的段里有哪些规格；别的分段方式是空的
     */
    public record BandItem(int seq, String name, BigDecimal lower, BigDecimal upper, List<String> specs) {
    }

    /** 数量单位字典的一条：一个启用的、按数量计量的品名的标准数量单位和可以换算的上传单位。 */
    public record UnitItem(String productCode, String productName, String standardUnit,
                           List<UnitConversionItem> conversions) {
    }

    /** 1 个上传单位等于 factor 个标准数量单位。 */
    public record UnitConversionItem(String uploadUnit, BigDecimal factor) {
    }

    /**
     * 标准取值字典的一条，kind 说明是哪一种，用不到的字段不出现：
     * <ul>
     *   <li>VALUES：一个品名一个维度的标准规格清单或标准取值表（productCode、dimCode、apiField、specNorm、
     *       otherLabel、blankLabel、values）；</li>
     *   <li>DN_MAP：公称口径与外径对照表，全平台一份（dnMap）；</li>
     *   <li>MERGE_GROUPS：一个品名族的规格合并组（specNorm、mergeGroups）；</li>
     *   <li>THEORY_WEIGHTS：一个型材品名的理论重量表（productCode、theoryWeights）。</li>
     * </ul>
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DimValuesItem(String kind, String productCode, String dimCode, String apiField, String specNorm,
                                String otherLabel, String blankLabel, List<StdValueItem> values,
                                List<DnMapItem> dnMap, List<MergeGroupItem> mergeGroups,
                                List<TheoryWeightItem> theoryWeights) {

        public static final String VALUES = "VALUES";
        public static final String DN_MAP = "DN_MAP";
        public static final String MERGE_GROUPS = "MERGE_GROUPS";
        public static final String THEORY_WEIGHTS = "THEORY_WEIGHTS";
    }

    /**
     * @param numValue 数值取值的数值；规格为 null
     * @param aliases  对全部企业起作用的别名、等价写法
     */
    public record StdValueItem(String code, String displayName, BigDecimal numValue, List<String> aliases) {
    }

    /**
     * @param kind  STD_OD 标准外径，OD 企业常报的外径写法，INCH 英制或俗称
     * @param value 外径的数值，毫米；叫法为 null
     */
    public record DnMapItem(String dn, String kind, String text, BigDecimal value) {
    }

    public record MergeGroupItem(String groupCode, List<String> specs) {
    }

    public record TheoryWeightItem(String model, BigDecimal kgPerMeter, String standard) {
    }
}
