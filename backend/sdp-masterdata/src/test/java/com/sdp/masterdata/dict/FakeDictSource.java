package com.sdp.masterdata.dict;

import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.dict.DictRows.BandMemberRow;
import com.sdp.masterdata.dict.DictRows.BandRow;
import com.sdp.masterdata.dict.DictRows.BandSchemeRow;
import com.sdp.masterdata.dict.DictRows.BrandAliasRow;
import com.sdp.masterdata.dict.DictRows.BrandCategoryRow;
import com.sdp.masterdata.dict.DictRows.BrandRow;
import com.sdp.masterdata.dict.DictRows.CategoryRow;
import com.sdp.masterdata.dict.DictRows.DimDefRow;
import com.sdp.masterdata.dict.DictRows.DnRow;
import com.sdp.masterdata.dict.DictRows.GradeAliasRow;
import com.sdp.masterdata.dict.DictRows.GradeRow;
import com.sdp.masterdata.dict.DictRows.MergeRow;
import com.sdp.masterdata.dict.DictRows.MillRow;
import com.sdp.masterdata.dict.DictRows.ProductRow;
import com.sdp.masterdata.dict.DictRows.RegionRow;
import com.sdp.masterdata.dict.DictRows.StdAliasRow;
import com.sdp.masterdata.dict.DictRows.StdValueRow;
import com.sdp.masterdata.dict.DictRows.TemplateDimRow;
import com.sdp.masterdata.dict.DictRows.TemplateRow;
import com.sdp.masterdata.dict.DictRows.UnitConvRow;
import com.sdp.masterdata.dict.DictRows.WeightRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 单元测试用的字典出处：数据放在内存里，可以改；记着版本号被问了几次、内容被读了几次；可以让它出错。
 */
final class FakeDictSource implements DictSource {

    final Map<DictType, String> versions = new EnumMap<>(DictType.class);
    final List<CategoryRow> categories = new ArrayList<>();
    final List<ProductRow> products = new ArrayList<>();
    final List<TemplateRow> templates = new ArrayList<>();
    final List<TemplateDimRow> templateDims = new ArrayList<>();
    final List<UnitConvRow> unitConversions = new ArrayList<>();
    final List<DimDefRow> dimDefs = new ArrayList<>();
    final List<BandSchemeRow> schemes = new ArrayList<>();
    final List<BandRow> bands = new ArrayList<>();
    final List<BandMemberRow> members = new ArrayList<>();
    final List<StdValueRow> stdValues = new ArrayList<>();
    final List<StdAliasRow> stdAliases = new ArrayList<>();
    final List<DnRow> dnEntries = new ArrayList<>();
    final List<MergeRow> mergeGroups = new ArrayList<>();
    final List<WeightRow> weights = new ArrayList<>();
    final List<GradeRow> grades = new ArrayList<>();
    final List<GradeAliasRow> gradeAliases = new ArrayList<>();
    final List<MillRow> mills = new ArrayList<>();
    final List<BrandRow> brands = new ArrayList<>();
    final List<BrandCategoryRow> brandCategories = new ArrayList<>();
    final List<BrandAliasRow> brandAliases = new ArrayList<>();
    final List<RegionRow> regions = new ArrayList<>();

    final AtomicInteger versionCalls = new AtomicInteger();
    final AtomicInteger contentCalls = new AtomicInteger();
    /** 不是 null 时，问版本号就抛它。 */
    volatile RuntimeException versionFailure;
    /** 下一次问版本号时，答完以后顺手做一件事，只做一次（模拟刚问完版本号别人就提交了变更）。 */
    volatile Runnable afterVersionRead;

    FakeDictSource() {
        for (DictType type : DictType.values()) {
            versions.put(type, "2026.11.01");
        }
    }

    /** 一小套够九种字典都有内容的数据。 */
    static FakeDictSource sample() {
        FakeDictSource s = new FakeDictSource();
        s.categories.add(new CategoryRow(1, "CONSTRUCTION", "建筑钢材", "TONNAGE", true, 10, true));
        s.categories.add(new CategoryRow(2, "PIPE", "管材", "TONNAGE", true, 20, true));
        s.categories.add(new CategoryRow(3, "ACCESSORY", "配套辅材", "QUANTITY", true, 30, true));
        s.categories.add(new CategoryRow(4, "STOPPED", "停用的大类", "TONNAGE", true, 40, false));
        s.categories.add(new CategoryRow(5, "REFUSED", "不受理的大类", "TONNAGE", false, 50, true));
        s.templates.add(new TemplateRow(11, "CONSTRUCTION", "建材"));
        s.templates.add(new TemplateRow(13, "PIPE", "管材"));
        s.templates.add(new TemplateRow(14, "SECTION", "型材"));
        s.templates.add(new TemplateRow(15, "OTHER", "其他品类"));
        s.templateDims.add(new TemplateDimRow(111, 11, 1, "SPEC", "规格", "DISCRETE", "mm", "diameter", true));
        s.templateDims.add(new TemplateDimRow(131, 13, 1, "SPEC", "规格", "DISCRETE", null, "nominalSize", true));
        s.templateDims.add(new TemplateDimRow(132, 13, 2, "WALL", "壁厚", "CONTINUOUS", "mm", "wallThickness", false));
        s.templateDims.add(new TemplateDimRow(141, 14, 1, "SPEC", "规格", "DISCRETE", null, "sectionModel", true));
        s.templateDims.add(new TemplateDimRow(142, 14, 2, "DIM2", "第二维度", "CONTINUOUS", null, "unitWeightKg", false));
        s.templateDims.add(new TemplateDimRow(151, 15, 1, "SPEC", "规格", "DISCRETE", null, "spec", false));
        s.products.add(new ProductRow(102, 1, "盘螺", 11, null, null, null, 20, true));
        s.products.add(new ProductRow(101, 1, "螺纹钢", 11, null, null, null, 10, true));
        s.products.add(new ProductRow(103, 1, "停用的品名", 11, null, null, null, 30, false));
        s.products.add(new ProductRow(199, 1, "其他品名", 15, null, null, null, 9999, true));
        s.products.add(new ProductRow(201, 2, "焊管", 13, null, null, null, 10, true));
        s.products.add(new ProductRow(202, 2, "工字钢", 14, null, "KG", "PER_METER", 20, true));
        s.products.add(new ProductRow(203, 2, "H型钢", 14, null, "NEG_TOLERANCE", null, 30, true));
        s.products.add(new ProductRow(301, 3, "钢筋连接套筒", 15, "个", null, null, 10, true));
        s.products.add(new ProductRow(302, 3, "停用的辅材", 15, "片", null, null, 20, false));
        s.products.add(new ProductRow(401, 4, "停用大类里的品名", 11, null, null, null, 10, true));
        s.unitConversions.add(new UnitConvRow(301, "枚", new BigDecimal("1.000000")));
        s.unitConversions.add(new UnitConvRow(301, "只", new BigDecimal("1.000000")));
        s.unitConversions.add(new UnitConvRow(301, "箱", new BigDecimal("12.500000")));
        s.dimDefs.add(new DimDefRow(111, 0, "BANDED", "SPEC_LIST", "EXACT", null, null));
        s.dimDefs.add(new DimDefRow(131, 0, "ACTUAL", "SPEC_LIST", "NOMINAL_DN", null, null));
        s.dimDefs.add(new DimDefRow(132, 0, "ACTUAL", "VALUE_TABLE", "NUMERIC", "其他壁厚", "未填壁厚"));
        s.dimDefs.add(new DimDefRow(141, 0, "BANDED", "SPEC_LIST", "EXACT", null, null));
        s.dimDefs.add(new DimDefRow(142, 0, "BANDED", "PRODUCT_DIM2", "NONE", null, "未分段"));
        s.dimDefs.add(new DimDefRow(111, 102, "ACTUAL", "SPEC_LIST", "EXACT", null, null));
        // 螺纹钢的规格按分段点分两段；盘螺的规格不分段（品名另有定义），它的这一套不该下发
        s.schemes.add(new BandSchemeRow(9001, 101, 111, "CUT", 2, LocalDate.of(2026, 11, 1)));
        s.schemes.add(new BandSchemeRow(9002, 102, 111, "CUT", 1, LocalDate.of(2026, 11, 1)));
        s.schemes.add(new BandSchemeRow(9003, 202, 142, "RATIO", 1, LocalDate.of(2026, 11, 1)));
        s.schemes.add(new BandSchemeRow(9004, 202, 141, "GROUP", 1, LocalDate.of(2026, 10, 1)));
        s.bands.add(new BandRow(90012, 9001, 2, "Φ20 及以上", new BigDecimal("20.0000"), null));
        s.bands.add(new BandRow(90011, 9001, 1, "Φ20 以下", null, new BigDecimal("20.0000")));
        s.bands.add(new BandRow(90021, 9002, 1, "全部", null, null));
        s.bands.add(new BandRow(90031, 9003, 1, "足公斤", new BigDecimal("0.9700"), null));
        s.bands.add(new BandRow(90041, 9004, 1, "小规格", null, null));
        s.members.add(new BandMemberRow(9004, 90041, "12"));
        s.members.add(new BandMemberRow(9004, 90041, "10"));
        s.stdValues.add(new StdValueRow(5002, 201, 132, "3.75", new BigDecimal("3.7500"), "3.75", 20));
        s.stdValues.add(new StdValueRow(5001, 201, 132, "2.75", new BigDecimal("2.7500"), "2.75", 10));
        s.stdValues.add(new StdValueRow(5003, 201, 131, "DN50", null, "DN50", 10));
        s.stdAliases.add(new StdAliasRow(6001, 5003, "2寸管"));
        s.dnEntries.add(new DnRow(7001, "DN50", "STD_OD", "60.3", new BigDecimal("60.300")));
        s.dnEntries.add(new DnRow(7002, "DN50", "INCH", "2寸", null));
        s.mergeGroups.add(new MergeRow("SQUARE_TUBE", 8001, "40*80"));
        s.mergeGroups.add(new MergeRow("SQUARE_TUBE", 8001, "50*70"));
        s.weights.add(new WeightRow(202, "20a", new BigDecimal("27.929"), "GB/T 706"));
        s.grades.add(new GradeRow(20002, "Q235B", "碳素结构钢", "GB/T 700"));
        s.grades.add(new GradeRow(20001, "HRB400E", "热轧带肋钢筋", "GB/T 1499.2"));
        s.gradeAliases.add(new GradeAliasRow(21002, 20001, "三级抗震"));
        s.gradeAliases.add(new GradeAliasRow(21001, 20001, "400E"));
        s.mills.add(new MillRow(31001, "东岳钢铁", "东岳集团"));
        s.brands.add(new BrandRow(30001, 31001L, "东岳", false));
        s.brands.add(new BrandRow(30000, null, "无品牌", true));
        s.brandCategories.add(new BrandCategoryRow(30001, "PIPE"));
        s.brandCategories.add(new BrandCategoryRow(30001, "CONSTRUCTION"));
        s.brandAliases.add(new BrandAliasRow(32001, 30001, "CONSTRUCTION", "东岳钢"));
        s.regions.add(new RegionRow("320500", "苏州市", 2, "320000"));
        s.regions.add(new RegionRow("320000", "江苏省", 1, ""));
        return s;
    }

    @Override
    public String version(DictType type) {
        versionCalls.incrementAndGet();
        RuntimeException failure = versionFailure;
        if (failure != null) {
            throw failure;
        }
        String version = versions.get(type);
        Runnable hook = afterVersionRead;
        if (hook != null) {
            afterVersionRead = null;
            hook.run();
        }
        return version;
    }

    private <T> List<T> read(List<T> rows) {
        contentCalls.incrementAndGet();
        return List.copyOf(rows);
    }

    @Override
    public List<CategoryRow> categories() {
        return read(categories);
    }

    @Override
    public List<ProductRow> products() {
        return read(products);
    }

    @Override
    public List<TemplateRow> templates() {
        return read(templates);
    }

    @Override
    public List<TemplateDimRow> templateDims() {
        return read(templateDims);
    }

    @Override
    public List<UnitConvRow> unitConversions() {
        return read(unitConversions);
    }

    @Override
    public List<DimDefRow> dimDefs() {
        return read(dimDefs);
    }

    @Override
    public List<BandSchemeRow> activeBandSchemes() {
        return read(schemes);
    }

    @Override
    public List<BandRow> bandsOf(Collection<Long> schemeIds) {
        return read(bands.stream().filter(band -> schemeIds.contains(band.schemeId())).toList());
    }

    @Override
    public List<BandMemberRow> bandMembersOf(Collection<Long> schemeIds) {
        return read(members.stream().filter(member -> schemeIds.contains(member.schemeId())).toList());
    }

    @Override
    public List<StdValueRow> enabledStdValues() {
        return read(stdValues);
    }

    @Override
    public List<StdAliasRow> sharedStdAliases() {
        return read(stdAliases);
    }

    @Override
    public List<DnRow> dnEntries() {
        return read(dnEntries);
    }

    @Override
    public List<MergeRow> mergeGroups() {
        return read(mergeGroups);
    }

    @Override
    public List<WeightRow> theoryWeights() {
        return read(weights);
    }

    @Override
    public List<GradeRow> enabledGrades() {
        return read(grades);
    }

    @Override
    public List<GradeAliasRow> gradeAliases() {
        return read(gradeAliases);
    }

    @Override
    public List<MillRow> mills() {
        return read(mills);
    }

    @Override
    public List<BrandRow> enabledBrands() {
        return read(brands);
    }

    @Override
    public List<BrandCategoryRow> brandCategories() {
        return read(brandCategories);
    }

    @Override
    public List<BrandAliasRow> brandAliases() {
        return read(brandAliases);
    }

    @Override
    public List<RegionRow> enabledRegions() {
        return read(regions);
    }
}
