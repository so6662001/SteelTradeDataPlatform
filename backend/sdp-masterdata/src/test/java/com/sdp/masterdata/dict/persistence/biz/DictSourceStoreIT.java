package com.sdp.masterdata.dict.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.dict.DictAssembler;
import com.sdp.masterdata.dict.DictContent;
import com.sdp.masterdata.dict.DictContentBuilder;
import com.sdp.masterdata.dict.DictEnums;
import com.sdp.masterdata.dict.DictItems.BandSchemeItem;
import com.sdp.masterdata.dict.DictItems.CategoryItem;
import com.sdp.masterdata.dict.DictItems.DimValuesItem;
import com.sdp.masterdata.dict.DictItems.MaterialItem;
import com.sdp.masterdata.dict.DictItems.MillItem;
import com.sdp.masterdata.dict.DictItems.ProductTemplateItem;
import com.sdp.masterdata.dict.DictItems.RegionItem;
import com.sdp.masterdata.dict.DictItems.UnitItem;
import com.sdp.masterdata.dict.DictJson;
import com.sdp.masterdata.dict.DictSource;
import com.sdp.masterdata.dict.DictVersionRule;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 字典的内容从真的业务库里读出来对不对：表是照迁移脚本建的临时表（it_dic_src_ 开头），数据是迁移里的初始数据加测试环境的种子
 * （原型里的生产厂家和品牌），和正式的测试环境一样。连库用业务后台服务的账号。
 */
@SdpIntegrationTest
class DictSourceStoreIT {

    private static DictItDb db;

    @BeforeAll
    static void create() {
        db = new DictItDb("src");
        db.create();
    }

    @AfterAll
    static void drop() {
        if (db != null) {
            db.close();
        }
    }

    @BeforeEach
    void restore() {
        db.restore();
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> build(DictType type) {
        return (List<T>) DictContentBuilder.build(type, db.store);
    }

    private int count(String table, String where) {
        return db.admin.queryForObject("SELECT COUNT(*) FROM " + db.t(table) + " WHERE " + where, Integer.class);
    }

    // ---------------------------------------------------------------- 内容

    @Test
    void 品类_九个大类三十八个品名_带其他品名归口() {
        List<CategoryItem> items = build(DictType.CATEGORY);

        assertThat(items).extracting(CategoryItem::code).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL",
                "MEDIUM_PLATE", "COLD_ROLLED_COATED", "PIPE", "SECTION_STEEL", "SPECIAL_STEEL", "STAINLESS_STEEL",
                "AUX_MATERIAL");
        assertThat(items.get(0).name()).isEqualTo("建筑钢材");
        assertThat(items.get(0).products()).extracting("code", "name").containsExactly(
                tuple("700101", "螺纹钢"), tuple("700102", "盘螺"), tuple("700103", "高线"),
                tuple("700199", "其他品名"));
        assertThat(items.stream().mapToInt(item -> item.products().size()).sum()).isEqualTo(38)
                .isEqualTo(count("md_product", "status = 'ENABLED'"));
    }

    @Test
    void 品类_停用的大类_不受理的大类_停用的品名都不下发() {
        db.admin.update("UPDATE " + db.t("md_category") + " SET status = 'DISABLED' WHERE category_id = 7008");
        db.admin.update("UPDATE " + db.t("md_category") + " SET accepted = 0 WHERE category_id = 7007");
        db.admin.update("UPDATE " + db.t("md_product") + " SET status = 'DISABLED' WHERE product_id = 700102");

        List<CategoryItem> items = build(DictType.CATEGORY);

        assertThat(items).extracting(CategoryItem::code).hasSize(7).doesNotContain("STAINLESS_STEEL", "SPECIAL_STEEL");
        assertThat(items.get(0).products()).extracting("name").containsExactly("螺纹钢", "高线", "其他品名");
    }

    @Test
    void 材质_二十三个牌号_别名只给别名_标准牌号自己那一行匹配词不算() {
        List<MaterialItem> items = build(DictType.MATERIAL);

        assertThat(items).hasSize(23).isSortedAccordingTo((a, b) -> a.code().compareTo(b.code()));
        assertThat(items).extracting(MaterialItem::code).contains("HRB400E", "Q235B", "KTH330-08");
        assertThat(items.stream().mapToInt(item -> item.aliases().size()).sum()).isEqualTo(79)
                .isEqualTo(count("md_material_alias", "kind = 'ALIAS'"));
        assertThat(count("md_material_alias", "kind = 'NAME'")).isEqualTo(23);
        assertThat(items).allSatisfy(item -> assertThat(item.aliases()).doesNotContain(item.code()));

        db.admin.update("UPDATE " + db.t("md_material_grade") + " SET status = 'DISABLED' WHERE grade_code = 'Q235B'");
        assertThat(DictSourceStoreIT.<MaterialItem>build(DictType.MATERIAL)).hasSize(22)
                .extracting(MaterialItem::code).doesNotContain("Q235B");
    }

    @Test
    void 生产厂家与品牌_八个品牌加无品牌_带厂家_适用大类_按大类的别名() {
        List<MillItem> items = build(DictType.MILL);

        assertThat(items).hasSize(9).isEqualTo(build(DictType.MILL));
        MillItem none = items.stream().filter(MillItem::noBrand).findFirst().orElseThrow();
        assertThat(none.name()).isEqualTo("无品牌");
        assertThat(none.millCode()).isNull();
        assertThat(none.millName()).isNull();
        assertThat(none.categoryCodes()).containsExactly("AUX_MATERIAL");
        assertThat(none.aliases()).extracting("alias").containsExactlyInAnyOrder("无", "/", "空", "杂牌", "散件");
        assertThat(items.stream().filter(item -> !item.noBrand())).hasSize(8)
                .allSatisfy(item -> {
                    assertThat(item.millCode()).isNotBlank();
                    assertThat(item.millName()).isNotBlank();
                    assertThat(item.categoryCodes()).isNotEmpty();
                });
        assertThat(items.stream().mapToInt(item -> item.categoryCodes().size()).sum())
                .isEqualTo(count("md_brand_category", "id > 0"));
        assertThat(items.stream().mapToInt(item -> item.aliases().size()).sum())
                .isEqualTo(count("md_brand_alias", "kind = 'ALIAS'"));
    }

    @Test
    void 生产厂家与品牌_停用的品牌不下发_品牌归哪家企业不下发() {
        db.admin.update("UPDATE " + db.t("md_brand") + " SET status = 'DISABLED' WHERE brand_id = 730002");
        db.admin.update("UPDATE " + db.t("md_brand") + " SET owner_enterprise_id = 9625001, owner_basis = "
                + "'IT_T_M1_06 商标注册号' WHERE brand_id = 730001");

        List<MillItem> items = build(DictType.MILL);

        assertThat(items).hasSize(8).extracting(MillItem::code).doesNotContain("730002").contains("730001");
        String text = new DictJson().write(new DictContent(DictType.MILL, "v", items));
        assertThat(text).doesNotContain("9625001").doesNotContain("商标注册号").doesNotContain("owner");
    }

    @Test
    void 地区_三百七十六个_省级没有上级_停用的不下发() {
        List<RegionItem> items = build(DictType.REGION);

        assertThat(items).hasSize(376).isSortedAccordingTo((a, b) -> a.code().compareTo(b.code()));
        assertThat(items.stream().filter(item -> item.parentCode() == null)).hasSize(34)
                .allSatisfy(item -> assertThat(item.code()).endsWith("0000"));
        RegionItem suzhou = items.stream().filter(item -> item.code().equals("320500")).findFirst().orElseThrow();
        assertThat(suzhou.name()).isEqualTo("苏州市");
        assertThat(suzhou.parentCode()).isEqualTo("320000");

        db.admin.update("UPDATE " + db.t("md_region") + " SET status = 'DISABLED' WHERE region_code = '320500'");
        assertThat(DictSourceStoreIT.<RegionItem>build(DictType.REGION)).hasSize(375)
                .extracting(RegionItem::code).doesNotContain("320500");
    }

    @Test
    void 统计维度模板_每个启用的品名一条_维度照模板_披露方式照品名的定义() {
        List<ProductTemplateItem> items = build(DictType.DIMENSION_TEMPLATES);

        assertThat(items).hasSize(38);
        ProductTemplateItem rebar = of(items, "700101");
        assertThat(rebar.productName()).isEqualTo("螺纹钢");
        assertThat(rebar.template()).isEqualTo("CONSTRUCTION");
        assertThat(rebar.measureType()).isEqualTo("TONNAGE");
        assertThat(rebar.dims()).singleElement().satisfies(dim -> {
            assertThat(dim.code()).isEqualTo("SPEC");
            assertThat(dim.apiField()).isEqualTo("diameter");
            assertThat(dim.valueKind()).isEqualTo("DISCRETE");
            assertThat(dim.required()).isTrue();
            assertThat(dim.discloseMode()).isEqualTo("BANDED");
        });
        ProductTemplateItem weldedPipe = of(items, "700501");
        assertThat(weldedPipe.dims()).extracting("code", "discloseMode").containsExactly(
                tuple("SPEC", "ACTUAL"),
                tuple("WALL_THICKNESS", "ACTUAL"));
        assertThat(items.stream().filter(item -> item.secondDim() != null)).as("型材四个品名有第二维度").hasSize(4)
                .allSatisfy(item -> {
                    assertThat(item.template()).isEqualTo("SECTION");
                    assertThat(item.secondDim()).isIn("KG_BAND", "NEG_BAND");
                });
        assertThat(items.stream().filter(item -> "QUANTITY".equals(item.measureType())))
                .hasSize(count("md_product", "category_id = 7009"));
    }

    private static ProductTemplateItem of(List<ProductTemplateItem> items, String productCode) {
        return items.stream().filter(item -> item.productCode().equals(productCode)).findFirst().orElseThrow();
    }

    @Test
    void 分段_只有现行的_按实际取值披露的维度不下发_段和成员都对() {
        List<BandSchemeItem> items = build(DictType.BANDS);

        int active = count("md_dim_band_scheme", "status = 'ACTIVE'");
        assertThat(active).as("初始数据里的二十套都是现行的").isEqualTo(20);
        assertThat(items).hasSize(20);
        assertThat(items.stream().mapToInt(item -> item.bands().size()).sum()).isEqualTo(56);
        assertThat(items.stream().flatMap(item -> item.bands().stream()).mapToInt(band -> band.specs().size()).sum())
                .isEqualTo(47);
        BandSchemeItem rebar = items.stream().filter(item -> item.productCode().equals("700101")).findFirst()
                .orElseThrow();
        assertThat(rebar.dimCode()).isEqualTo("SPEC");
        assertThat(rebar.schemeVersion()).isEqualTo(1);
        assertThat(rebar.bands()).extracting("seq").containsExactly(1, 2, 3);
        assertThat(rebar.bands()).allSatisfy(band -> assertThat(band.specs()).isNotEmpty());

        // 被取代的不下发；发了新的一套以后只有新的
        db.admin.update("UPDATE " + db.t("md_dim_band_scheme") + " SET status = 'RETIRED' WHERE product_id = 700101");
        assertThat(DictSourceStoreIT.<BandSchemeItem>build(DictType.BANDS)).hasSize(19)
                .extracting(BandSchemeItem::productCode).doesNotContain("700101");

        // 初始数据里按实际取值披露的维度本来就没有分段。这里让盘螺的规格另有定义、改成按实际取值披露：
        // 它那一套分段在库里还是现行的，但不下发；同一个维度上别的品名不受影响
        db.admin.update("INSERT INTO " + db.t("md_dim_def") + " (dim_id, product_id, disclose_mode, value_source, "
                + "spec_norm, round_scale, other_label, blank_label, updated_by, updated_at) VALUES "
                + "(71011, 700102, 'ACTUAL', 'SPEC_LIST', 'EXACT', NULL, NULL, NULL, 0, NOW(3))");
        assertThat(count("md_dim_band_scheme", "status = 'ACTIVE' AND product_id = 700102")).isEqualTo(1);
        assertThat(DictSourceStoreIT.<BandSchemeItem>build(DictType.BANDS)).hasSize(18)
                .extracting(BandSchemeItem::productCode).doesNotContain("700102").contains("700103");
    }

    @Test
    void 分段_数字不带多余的零() {
        List<BandSchemeItem> items = build(DictType.BANDS);

        List<BigDecimal> bounds = items.stream().flatMap(item -> item.bands().stream())
                .flatMap(band -> Stream.of(band.lower(), band.upper())).filter(Objects::nonNull).toList();
        assertThat(bounds).isNotEmpty().allSatisfy(bound -> {
            assertThat(bound.toPlainString()).isEqualTo(bound.toString());
            assertThat(bound.toPlainString()).doesNotMatch(".*\\.\\d*0");
        });
    }

    @Test
    void 数量单位_非钢材的品名才有_换算关系跟着品名() {
        List<UnitItem> items = build(DictType.UNITS);

        assertThat(items).hasSize(count("md_product", "std_quantity_unit IS NOT NULL")).isNotEmpty()
                .allSatisfy(item -> assertThat(item.standardUnit()).isNotBlank());
        assertThat(items.stream().mapToInt(item -> item.conversions().size()).sum()).isEqualTo(3)
                .isEqualTo(count("md_product_unit_conv", "conv_id > 0"));
        assertThat(items.stream().flatMap(item -> item.conversions().stream()))
                .allSatisfy(conversion -> assertThat(conversion.factor()).isEqualByComparingTo("1"));
    }

    @Test
    void 标准取值_取值表_对照表_合并组_理论重量四块都有() {
        List<DimValuesItem> items = build(DictType.DIMENSION_VALUES);

        List<DimValuesItem> values = items.stream().filter(item -> item.kind().equals("VALUES")).toList();
        assertThat(values.stream().mapToInt(item -> item.values().size()).sum()).isEqualTo(256)
                .isEqualTo(count("md_dim_std_value", "status = 'ENABLED'"));
        assertThat(values).allSatisfy(item -> {
            assertThat(item.productCode()).isNotBlank();
            assertThat(item.dimCode()).isNotBlank();
            assertThat(item.specNorm()).isNotBlank();
        });
        DimValuesItem dn = items.stream().filter(item -> item.kind().equals("DN_MAP")).findFirst().orElseThrow();
        assertThat(dn.dnMap()).hasSize(61);
        List<DimValuesItem> groups = items.stream().filter(item -> item.kind().equals("MERGE_GROUPS")).toList();
        assertThat(groups.stream().flatMap(item -> item.mergeGroups().stream())).hasSize(3);
        assertThat(groups.stream().flatMap(item -> item.mergeGroups().stream())
                .mapToInt(group -> group.specs().size()).sum()).isEqualTo(6);
        assertThat(items.stream().filter(item -> item.kind().equals("THEORY_WEIGHTS"))
                .mapToInt(item -> item.theoryWeights().size()).sum()).isEqualTo(13);
    }

    @Test
    void 标准取值_停用的不下发_企业自己的别名不下发_平台的别名下发() {
        Map<String, Object> value = db.admin.queryForMap("SELECT value_id, product_id, dim_id, code FROM "
                + db.t("md_dim_std_value") + " WHERE product_id = 700501 ORDER BY value_id LIMIT 1");
        long valueId = ((Number) value.get("value_id")).longValue();
        String code = (String) value.get("code");
        insertAlias(9_625_000_000_001L, value, 0L, "IT_T_M1_06 平台别名");
        insertAlias(9_625_000_000_002L, value, 9_625_001L, "IT_T_M1_06 企业别名");

        List<DimValuesItem> items = build(DictType.DIMENSION_VALUES);

        String text = new DictJson().write(new DictContent(DictType.DIMENSION_VALUES, "v", items));
        assertThat(text).contains("IT_T_M1_06 平台别名").doesNotContain("IT_T_M1_06 企业别名").doesNotContain("9625001");
        assertThat(items.stream().filter(item -> "VALUES".equals(item.kind()) && "700501".equals(item.productCode()))
                .flatMap(item -> item.values().stream()).filter(v -> v.code().equals(code)).findFirst().orElseThrow()
                .aliases()).containsExactly("IT_T_M1_06 平台别名");

        db.admin.update("UPDATE " + db.t("md_dim_std_value") + " SET status = 'DISABLED' WHERE value_id = ?", valueId);
        List<DimValuesItem> after = build(DictType.DIMENSION_VALUES);
        assertThat(after.stream().filter(item -> "VALUES".equals(item.kind())).mapToInt(item -> item.values().size())
                .sum()).isEqualTo(255);
        assertThat(new DictJson().write(new DictContent(DictType.DIMENSION_VALUES, "v", after)))
                .doesNotContain("IT_T_M1_06 平台别名");
    }

    private void insertAlias(long aliasId, Map<String, Object> value, long enterpriseId, String text) {
        db.admin.update("INSERT INTO " + db.t("md_dim_std_alias") + " (alias_id, product_id, dim_id, match_key, "
                + "enterprise_id, alias_text, value_id, created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, 0, NOW(3))",
                aliasId, value.get("product_id"), value.get("dim_id"), "it_t_m1_06#" + aliasId, enterpriseId, text,
                value.get("value_id"));
    }

    // ---------------------------------------------------------------- 版本号

    @Test
    void 版本号_六种直接是版本记录里的标签() {
        for (DictType type : List.of(DictType.CATEGORY, DictType.MATERIAL, DictType.MILL, DictType.BANDS,
                DictType.UNITS, DictType.DIMENSION_VALUES)) {
            assertThat(db.store.version(type)).as(type.code()).isEqualTo("2026.11.01")
                    .isEqualTo(db.versions.current(type).label());
        }
        db.activate(List.of(DictType.BANDS), () -> {
        });
        assertThat(db.store.version(DictType.BANDS)).isEqualTo(db.versions.current(DictType.BANDS).label())
                .isNotEqualTo("2026.11.01");
        assertThat(db.store.version(DictType.CATEGORY)).isEqualTo("2026.11.01");
    }

    @Test
    void 版本号_地区的带上最近一批同步的序号_同步了一批就变() {
        assertThat(db.store.version(DictType.REGION)).isEqualTo("2026.11.01-r1");

        db.admin.update("INSERT INTO " + db.t("md_region_sync") + " (sync_id, sync_seq, version, origin, source_note, "
                + "added_count, renamed_count, moved_count, disabled_count, reenabled_count, operator_id, "
                + "operator_name, applied_at) VALUES (9625000000003, 2, '2026', 'IMPORT', 'IT_T_M1_06', 0, 1, 0, 0, 0, "
                + "9625001, 'IT_T_M1_06', NOW(3))");

        assertThat(db.store.version(DictType.REGION)).isEqualTo("2026.11.01-r2");
        assertThat(db.versions.current(DictType.REGION).label()).as("版本记录里的没有人涨（OQ-196）")
                .isEqualTo("2026.11.01");

        db.admin.update("DELETE FROM " + db.t("md_region_sync") + " WHERE sync_id > 0");
        assertThat(db.store.version(DictType.REGION)).as("一批都没有").isEqualTo("2026.11.01-r0");
    }

    @Test
    void 版本号_枚举的带上内容的指纹() {
        assertThat(db.store.version(DictType.ENUM)).isEqualTo("2026.11.01-e" + DictEnums.fingerprint())
                .isEqualTo(DictVersionRule.enums("2026.11.01", DictEnums.fingerprint()));
    }

    @Test
    void 版本号_统计维度模板的带上品类字典的版本序号_新增品名只涨品类字典的版本它也跟着变() {
        assertThat(db.store.version(DictType.DIMENSION_TEMPLATES)).isEqualTo("2026.11.01-c1");

        // 变更单“新增品名”涨的是品类、数量单位两种（ChangeOpKind.PRODUCT_CREATE），不涨统计维度模板
        db.activate(List.of(DictType.CATEGORY, DictType.UNITS), () -> {
        });

        assertThat(db.versions.current(DictType.DIMENSION_TEMPLATES).label()).isEqualTo("2026.11.01");
        assertThat(db.store.version(DictType.DIMENSION_TEMPLATES)).isEqualTo("2026.11.01-c2");

        db.activate(List.of(DictType.DIMENSION_TEMPLATES), () -> {
        });
        assertThat(db.store.version(DictType.DIMENSION_TEMPLATES))
                .isEqualTo(db.versions.current(DictType.DIMENSION_TEMPLATES).label() + "-c2");
    }

    @ParameterizedTest
    @EnumSource(DictType.class)
    void 版本号_九种的写法都过得了校验_ERP_原样带回来就能比(DictType type) {
        String version = db.store.version(type);

        assertThat(DictVersionRule.requireWellFormed(version)).isEqualTo(version);
        assertThat(version.length()).isLessThanOrEqualTo(DictVersionRule.MAX_LENGTH);
    }

    @Test
    void 版本号_这种字典没有版本记录_报错_不当成空() {
        db.admin.update("DELETE FROM " + db.t("md_dict_version") + " WHERE dict_type = 'bands'");

        assertThatThrownBy(() -> db.store.version(DictType.BANDS)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("bands");
    }

    // ---------------------------------------------------------------- 内容和版本号是一起的

    @ParameterizedTest
    @EnumSource(DictType.class)
    void 九种字典都装得出来_存成文字再读回来一样(DictType type) {
        DictContent content = db.assembler().load(type);

        assertThat(content.version()).isEqualTo(db.store.version(type));
        assertThat(content.items()).isNotEmpty();
        DictJson json = new DictJson();
        assertThat(json.read(type, content.version(), json.write(content))).contains(content);
    }

    @Test
    void 没提交的变更看不到_回滚了不留痕_提交了内容和版本号一起变() {
        DictContent before = db.assembler().load(DictType.MATERIAL);

        assertThatThrownBy(() -> db.activate(List.of(DictType.MATERIAL), () -> {
            disableQ235B();
            // 事务还没提交：别的连接读到的还是原来的
            assertThat(onAnotherConnection(() -> db.assembler().load(DictType.MATERIAL))).isEqualTo(before);
            throw new IllegalStateException("IT_T_M1_06 回滚");
        })).hasMessage("IT_T_M1_06 回滚");
        assertThat(db.assembler().load(DictType.MATERIAL)).as("回滚了，内容和版本号都没变").isEqualTo(before);

        db.activate(List.of(DictType.MATERIAL), DictSourceStoreIT::disableQ235B);

        DictContent after = db.assembler().load(DictType.MATERIAL);
        assertThat(after.version()).isNotEqualTo(before.version());
        assertThat(after.items()).hasSize(before.items().size() - 1);
    }

    /**
     * 读完版本号、还没读内容的时候，别的连接提交了一次变更：装出来的内容和版本号仍然是同一时刻的（都是变更以前的）。
     * 版本号是共用缓存的键，错位了就会把新内容存在旧版本号下面，别的实例一直拿不到对的。
     */
    @Test
    void 读版本号和读内容之间别人提交了变更_装出来的版本号和内容还是配着的() {
        DictContent before = db.assembler().load(DictType.MATERIAL);
        DictSource racing = afterVersionRead(() -> onAnotherConnection(
                () -> db.activate(List.of(DictType.MATERIAL), DictSourceStoreIT::disableQ235B)));

        DictContent loaded = new DictAssembler(racing, db.bizTransaction).load(DictType.MATERIAL);

        assertThat(loaded).as("一个事务里读的：看到的是事务开始那一刻的").isEqualTo(before);
        DictContent after = db.assembler().load(DictType.MATERIAL);
        assertThat(after.version()).isNotEqualTo(before.version());
        assertThat(after.items()).hasSize(before.items().size() - 1);
    }

    /** 上一条的反面：不放在一个事务里读，就会装出“旧版本号、新内容”。事务不是摆设。 */
    @Test
    void 不在一个事务里读_版本号和内容会错位() {
        DictContent before = db.assembler().load(DictType.MATERIAL);
        DictSource racing = afterVersionRead(() -> onAnotherConnection(
                () -> db.activate(List.of(DictType.MATERIAL), DictSourceStoreIT::disableQ235B)));

        DictContent loaded = new DictAssembler(racing, TransactionOperations.withoutTransaction())
                .load(DictType.MATERIAL);

        assertThat(loaded.version()).isEqualTo(before.version());
        assertThat(loaded.items()).as("旧版本号下面是新内容").hasSize(before.items().size() - 1);
    }

    private static void disableQ235B() {
        db.biz.update("UPDATE " + db.t("md_material_grade") + " SET status = 'DISABLED' WHERE grade_code = 'Q235B'");
    }

    /** 在另一个线程里做（另一条连接、另一个事务），做完才回来。 */
    private static <T> T onAnotherConnection(Supplier<T> work) {
        return CompletableFuture.supplyAsync(work).join();
    }

    /** 真的 Store 外面包一层：第一次读完版本号以后做一件事。 */
    private static DictSource afterVersionRead(Runnable hook) {
        AtomicReference<Runnable> once = new AtomicReference<>(hook);
        return (DictSource) Proxy.newProxyInstance(DictSource.class.getClassLoader(), new Class<?>[] {DictSource.class},
                (proxy, method, args) -> {
                    Object result;
                    try {
                        result = method.invoke(db.store, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                    Runnable run = "version".equals(method.getName()) ? once.getAndSet(null) : null;
                    if (run != null) {
                        run.run();
                    }
                    return result;
                });
    }
}
