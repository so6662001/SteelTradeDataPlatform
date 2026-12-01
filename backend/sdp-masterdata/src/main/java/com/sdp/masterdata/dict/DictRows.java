package com.sdp.masterdata.dict;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 装配字典用到的各张表的行。只带字典里要下发的列：企业专属的东西（品牌归在哪家企业名下、只对一家企业起作用的别名）
 * 在读库的时候就不取，后面的代码想带也带不出去。
 */
public final class DictRows {

    private DictRows() {
    }

    public record CategoryRow(long categoryId, String code, String name, String measureType, boolean accepted,
                              int sortNo, boolean enabled) {
    }

    public record ProductRow(long productId, long categoryId, String name, long templateId, String quantityUnit,
                             String dim2Type, String kgBasis, int sortNo, boolean enabled) {
    }

    public record TemplateRow(long templateId, String code, String name) {
    }

    public record TemplateDimRow(long dimId, long templateId, int seq, String code, String name, String valueKind,
                                 String unit, String apiField, boolean required) {
    }

    public record UnitConvRow(long productId, String uploadUnit, BigDecimal factor) {
    }

    /** productId 是 0 的是模板里这个维度的默认定义。 */
    public record DimDefRow(long dimId, long productId, String discloseMode, String valueSource, String specNorm,
                            String otherLabel, String blankLabel) {
    }

    public record BandSchemeRow(long schemeId, long productId, long dimId, String kind, int versionNo,
                                LocalDate effectiveDate) {
    }

    public record BandRow(long bandId, long schemeId, int seq, String name, BigDecimal lower, BigDecimal upper) {
    }

    public record BandMemberRow(long schemeId, long bandId, String specCode) {
    }

    public record StdValueRow(long valueId, long productId, long dimId, String code, BigDecimal numValue,
                              String displayName, int sortNo) {
    }

    public record StdAliasRow(long aliasId, long valueId, String aliasText) {
    }

    public record DnRow(long mapId, String dnCode, String kind, String text, BigDecimal numValue) {
    }

    public record MergeRow(String specNorm, long groupId, String specCode) {
    }

    public record WeightRow(long productId, String modelCode, BigDecimal kgPerMeter, String standard) {
    }

    public record GradeRow(long gradeId, String code, String steelFamily, String standard) {
    }

    public record GradeAliasRow(long aliasId, long gradeId, String alias) {
    }

    public record MillRow(long millId, String name, String groupName) {
    }

    public record BrandRow(long brandId, Long millId, String name, boolean standardValue) {
    }

    public record BrandCategoryRow(long brandId, String categoryCode) {
    }

    public record BrandAliasRow(long aliasId, long brandId, String categoryCode, String alias) {
    }

    public record RegionRow(String code, String name, int level, String parentCode) {
    }
}
