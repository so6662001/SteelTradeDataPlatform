package com.sdp.masterdata.dict;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.dict.DictItems.BandItem;
import com.sdp.masterdata.dict.DictItems.BandSchemeItem;
import com.sdp.masterdata.dict.DictItems.BrandAliasItem;
import com.sdp.masterdata.dict.DictItems.CategoryItem;
import com.sdp.masterdata.dict.DictItems.DimValuesItem;
import com.sdp.masterdata.dict.DictItems.DnMapItem;
import com.sdp.masterdata.dict.DictItems.MaterialItem;
import com.sdp.masterdata.dict.DictItems.MergeGroupItem;
import com.sdp.masterdata.dict.DictItems.MillItem;
import com.sdp.masterdata.dict.DictItems.ProductRef;
import com.sdp.masterdata.dict.DictItems.ProductTemplateItem;
import com.sdp.masterdata.dict.DictItems.RegionItem;
import com.sdp.masterdata.dict.DictItems.StdValueItem;
import com.sdp.masterdata.dict.DictItems.TemplateDimItem;
import com.sdp.masterdata.dict.DictItems.TheoryWeightItem;
import com.sdp.masterdata.dict.DictItems.UnitConversionItem;
import com.sdp.masterdata.dict.DictItems.UnitItem;
import com.sdp.masterdata.dict.DictRows.CategoryRow;
import com.sdp.masterdata.dict.DictRows.ProductRow;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class DictContentBuilderTest {

    private final FakeDictSource source = FakeDictSource.sample();

    @Test
    void 品类字典_只有启用且受理的大类和启用的品名_按排序号_结构照原型() {
        List<CategoryItem> items = DictContentBuilder.categories(source);

        assertThat(items).extracting(CategoryItem::code).containsExactly("CONSTRUCTION", "PIPE", "ACCESSORY");
        assertThat(items.get(0)).isEqualTo(new CategoryItem("CONSTRUCTION", "建筑钢材", List.of(
                new ProductRef("101", "螺纹钢"), new ProductRef("102", "盘螺"), new ProductRef("199", "其他品名"))));
        assertThat(items.get(2).products()).containsExactly(new ProductRef("301", "钢筋连接套筒"));
        // 原型的响应示例里一个大类只有 code、name、products，品名只有 code、name
        assertThat(components(CategoryItem.class)).containsExactly("code", "name", "products");
        assertThat(components(ProductRef.class)).containsExactly("code", "name");
    }

    @Test
    void 材质字典_按牌号排_别名按登记的先后() {
        assertThat(DictContentBuilder.materials(source)).containsExactly(
                new MaterialItem("HRB400E", "热轧带肋钢筋", "GB/T 1499.2", List.of("400E", "三级抗震")),
                new MaterialItem("Q235B", "碳素结构钢", "GB/T 700", List.of()));
    }

    @Test
    void 生产厂家字典_按品牌给_无品牌没有厂家_不带归属企业() {
        assertThat(DictContentBuilder.mills(source)).containsExactly(
                new MillItem("30000", "无品牌", true, null, null, null, List.of(), List.of()),
                new MillItem("30001", "东岳", false, "31001", "东岳钢铁", "东岳集团", List.of("CONSTRUCTION", "PIPE"),
                        List.of(new BrandAliasItem("CONSTRUCTION", "东岳钢"))));
        // 品牌归在哪家企业名下是企业的信息，不下发
        assertThat(components(MillItem.class)).noneMatch(name -> name.toLowerCase().contains("owner")
                || name.toLowerCase().contains("enterprise"));
    }

    @Test
    void 地区字典_按代码排_省级没有上级() {
        assertThat(DictContentBuilder.regions(source)).containsExactly(
                new RegionItem("320000", "江苏省", 1, null), new RegionItem("320500", "苏州市", 2, "320000"));
    }

    @Test
    void 统计维度模板字典_按品名给_带计量类型和各维度的披露方式_型材带第二维度和公斤数口径() {
        List<ProductTemplateItem> items = DictContentBuilder.templates(source);

        assertThat(items).extracting(ProductTemplateItem::productCode)
                .as("启用的品名都在，包括停用大类里的；停用的品名不在")
                .containsExactly("101", "102", "199", "201", "202", "203", "301", "401");
        assertThat(items.get(0)).isEqualTo(new ProductTemplateItem("101", "螺纹钢", "CONSTRUCTION", "建材", "TONNAGE",
                List.of(new TemplateDimItem(1, "SPEC", "规格", "diameter", "DISCRETE", "mm", true, "BANDED")),
                null, null));
        assertThat(items.get(1).dims().get(0).discloseMode()).as("盘螺的规格另有定义：按实际取值").isEqualTo("ACTUAL");
        assertThat(items.get(3).dims()).extracting(TemplateDimItem::apiField, TemplateDimItem::required,
                TemplateDimItem::discloseMode).containsExactly(
                        tuple("nominalSize", true, "ACTUAL"),
                        tuple("wallThickness", false, "ACTUAL"));
        assertThat(items.get(4)).extracting(ProductTemplateItem::secondDim, ProductTemplateItem::unitWeightBasis)
                .as("工字钢：公斤段，每米重量").containsExactly("KG_BAND", "PER_METER");
        assertThat(items.get(5)).extracting(ProductTemplateItem::secondDim, ProductTemplateItem::unitWeightBasis)
                .as("H 型钢：负差段").containsExactly("NEG_BAND", null);
        assertThat(items.get(6).measureType()).as("非钢材按数量").isEqualTo("QUANTITY");
        assertThat(items.get(6).dims().get(0).discloseMode()).as("没有定义补充的维度按分段").isEqualTo("BANDED");
    }

    @Test
    void 第二维度的键值照原型() {
        assertThat(DictContentBuilder.secondDim("KG")).isEqualTo("KG_BAND");
        assertThat(DictContentBuilder.secondDim("NEG_TOLERANCE")).isEqualTo("NEG_BAND");
        assertThat(DictContentBuilder.secondDim(null)).isNull();
    }

    @Test
    void 分段字典_只有现行且分段披露的_段按序号_数值去掉末尾的零_规格归组的带成员() {
        List<BandSchemeItem> items = DictContentBuilder.bands(source);

        assertThat(items).extracting(BandSchemeItem::productCode, BandSchemeItem::dimCode)
                .as("盘螺的规格按实际取值披露，它的分段不下发")
                .containsExactly(tuple("101", "SPEC"),
                        tuple("202", "SPEC"),
                        tuple("202", "DIM2"));
        assertThat(items.get(0)).isEqualTo(new BandSchemeItem("101", "SPEC", "diameter", "CUT", 2, "2026-11-01",
                List.of(new BandItem(1, "Φ20 以下", null, new BigDecimal("20"), List.of()),
                        new BandItem(2, "Φ20 及以上", new BigDecimal("20"), null, List.of()))));
        assertThat(items.get(1).bands()).containsExactly(new BandItem(1, "小规格", null, null, List.of("10", "12")));
        assertThat(items.get(2).kind()).isEqualTo("RATIO");
        assertThat(items.get(2).bands().get(0).lower()).isEqualTo(new BigDecimal("0.97"));
    }

    @Test
    void 数量单位字典_只有按数量计量的启用品名_换算比例去掉末尾的零() {
        assertThat(DictContentBuilder.units(source)).containsExactly(new UnitItem("301", "钢筋连接套筒", "个",
                List.of(new UnitConversionItem("只", new BigDecimal("1")),
                        new UnitConversionItem("枚", new BigDecimal("1")),
                        new UnitConversionItem("箱", new BigDecimal("12.5")))));
    }

    @Test
    void 标准取值字典_四种条目() {
        List<DimValuesItem> items = DictContentBuilder.dimensionValues(source);

        assertThat(items).extracting(DimValuesItem::kind).containsExactly("VALUES", "VALUES", "DN_MAP",
                "MERGE_GROUPS", "THEORY_WEIGHTS");
        assertThat(items.get(0)).as("焊管的规格：维度在模板里排第一").isEqualTo(new DimValuesItem("VALUES", "201", "SPEC",
                "nominalSize", "NOMINAL_DN", null, null,
                List.of(new StdValueItem("DN50", "DN50", null, List.of("2寸管"))), null, null, null));
        assertThat(items.get(1).values()).as("焊管的壁厚：按排序号").containsExactly(
                new StdValueItem("2.75", "2.75", new BigDecimal("2.75"), List.of()),
                new StdValueItem("3.75", "3.75", new BigDecimal("3.75"), List.of()));
        assertThat(items.get(1)).extracting(DimValuesItem::otherLabel, DimValuesItem::blankLabel)
                .containsExactly("其他壁厚", "未填壁厚");
        assertThat(items.get(2).dnMap()).containsExactly(new DnMapItem("DN50", "INCH", "2寸", null),
                new DnMapItem("DN50", "STD_OD", "60.3", new BigDecimal("60.3")));
        assertThat(items.get(3)).extracting(DimValuesItem::specNorm, DimValuesItem::mergeGroups)
                .containsExactly("SQUARE_TUBE", List.of(new MergeGroupItem("8001", List.of("40*80", "50*70"))));
        assertThat(items.get(4)).extracting(DimValuesItem::productCode, DimValuesItem::theoryWeights)
                .containsExactly("202", List.of(new TheoryWeightItem("20a", new BigDecimal("27.929"), "GB/T 706")));
    }

    @Test
    void 枚举字典就是代码里的那一份() {
        assertThat(DictContentBuilder.build(DictType.ENUM, source)).isEqualTo(DictEnums.items());
        assertThat(source.contentCalls.get()).as("不读库").isZero();
    }

    @Test
    void 大类的变化只影响品类字典() {
        // 改大类名称、停用大类、调整受理范围只涨品类字典的版本号，所以别的字典的内容不能跟着大类变
        List<?> templates = DictContentBuilder.templates(source);
        List<?> units = DictContentBuilder.units(source);
        List<?> bands = DictContentBuilder.bands(source);
        List<?> values = DictContentBuilder.dimensionValues(source);

        source.categories.replaceAll(c -> new CategoryRow(c.categoryId(), c.code(), c.name() + "（改名）",
                c.measureType(), true, c.sortNo() + 7, !c.enabled()));

        assertThat(DictContentBuilder.templates(source)).isEqualTo(templates);
        assertThat(DictContentBuilder.units(source)).isEqualTo(units);
        assertThat(DictContentBuilder.bands(source)).isEqualTo(bands);
        assertThat(DictContentBuilder.dimensionValues(source)).isEqualTo(values);
        assertThat(DictContentBuilder.categories(source)).extracting(CategoryItem::code)
                .containsExactly("STOPPED");
    }

    @Test
    void 品名改名_停用_改归别的大类不影响分段字典和标准取值字典() {
        // 这些操作不涨分段字典、标准取值字典的版本号（ChangeOpKind），所以它们的条目里只有品名的标识
        List<?> bands = DictContentBuilder.bands(source);
        List<?> values = DictContentBuilder.dimensionValues(source);

        source.products.replaceAll(p -> new ProductRow(p.productId(), p.categoryId() == 1 ? 2 : 1, p.name() + "（改名）",
                p.templateId(), p.quantityUnit(), p.dim2Type(), p.kgBasis(), p.sortNo() + 3, !p.enabled()));

        assertThat(DictContentBuilder.bands(source)).isEqualTo(bands);
        assertThat(DictContentBuilder.dimensionValues(source)).isEqualTo(values);
        for (Class<?> type : List.of(BandSchemeItem.class, DimValuesItem.class)) {
            assertThat(components(type)).as(type.getSimpleName()).doesNotContain("productName", "categoryCode");
        }
        for (Class<?> type : List.of(ProductTemplateItem.class, UnitItem.class)) {
            assertThat(components(type)).as(type.getSimpleName() + "：品名改归别的大类不涨它的版本号")
                    .doesNotContain("categoryCode", "categoryName");
        }
    }

    @Test
    void 品名改归别的大类_数量单位字典的内容和先后都不变() {
        // “品名改归别的大类”只涨品类字典的版本号（ChangeOpKind.PRODUCT_MOVE）
        source.products.add(new ProductRow(150, 1, "按套卖的", 15, "套", null, null, 5, true));
        List<UnitItem> units = DictContentBuilder.units(source);
        assertThat(units).extracting(UnitItem::productCode).containsExactly("150", "301");

        source.products.replaceAll(p -> p.productId() != 150 ? p : new ProductRow(150, 4, p.name(), p.templateId(),
                p.quantityUnit(), p.dim2Type(), p.kgBasis(), 9000, true));

        assertThat(DictContentBuilder.units(source)).isEqualTo(units);
    }

    @Test
    void 数值去掉末尾的零_不用科学计数法() {
        assertThat(DictContentBuilder.plain(new BigDecimal("20.0000"))).isEqualTo(new BigDecimal("20"));
        assertThat(DictContentBuilder.plain(new BigDecimal("1500.0000")).toString()).isEqualTo("1500");
        assertThat(DictContentBuilder.plain(new BigDecimal("0.9700"))).isEqualTo(new BigDecimal("0.97"));
        assertThat(DictContentBuilder.plain(null)).isNull();
    }

    private static List<String> components(Class<?> record) {
        return Arrays.stream(record.getRecordComponents()).map(RecordComponent::getName).toList();
    }
}
