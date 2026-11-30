package com.sdp.masterdata.dimension.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.masterdata.category.CategoryDirectory.ProductInfo;
import com.sdp.masterdata.category.CategoryErrorCode;
import com.sdp.masterdata.dimension.BandScheme;
import com.sdp.masterdata.dimension.DimDef;
import com.sdp.masterdata.dimension.DimensionAdminService.NormRules;
import com.sdp.masterdata.dimension.DimensionAdminService.TemplateDimensions;
import com.sdp.masterdata.dimension.DimensionErrorCode;
import com.sdp.masterdata.dimension.DnEntry;
import com.sdp.masterdata.dimension.MergeGroup;
import com.sdp.masterdata.dimension.NormalizedSpec;
import com.sdp.masterdata.dimension.NormalizedSpec.Kind;
import com.sdp.masterdata.dimension.ProductDimensions;
import com.sdp.masterdata.dimension.ProductDimensions.Dim2Band;
import com.sdp.masterdata.dimension.ProductDimensions.DimView;
import com.sdp.masterdata.dimension.RollupLevel;
import com.sdp.masterdata.dimension.RollupLevel.Grain;
import com.sdp.masterdata.dimension.SpecKeys;
import com.sdp.masterdata.dimension.StdAlias;
import com.sdp.masterdata.dimension.StdValue;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 给别的模块用的只读查询入口、运营后台页面的查询，和迁移脚本里的初始数据，连真的 TiDB。
 * 表是照迁移脚本建的临时表（it_dim_dir_ 开头），里面是 V118 的初始数据；品名和模板读正式的品类树。
 */
@SdpIntegrationTest
class DimensionDirectoryIT {

    private static final long REBAR = 700101;
    private static final long HOT_COIL = 700201;
    private static final long WELDED_PIPE = 700501;
    private static final long GALVANIZED_PIPE = 700502;
    private static final long SEAMLESS_PIPE = 700503;
    private static final long SQUARE_TUBE = 700504;
    private static final long H_BEAM = 700601;
    private static final long I_BEAM = 700602;
    private static final long ANGLE = 700604;
    private static final long COUPLER = 700901;
    private static final long LONG_TAIL = 700199;

    private static DimensionItDb db;
    private static final Map<String, Long> PRODUCT_IDS = new HashMap<>();

    @BeforeAll
    static void createTables() {
        db = new DimensionItDb("dir");
        db.create();
        db.categories.tree().categories().forEach(node -> node.products().stream()
                .filter(p -> !p.product().longTail())
                .forEach(p -> PRODUCT_IDS.put(p.product().name(), p.product().productId())));
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    private static NormalizedSpec normalize(long productId, String raw) {
        return db.directory.normalize(productId, raw, StdAlias.ALL_ENTERPRISES).orElseThrow();
    }

    // ---------------------------------------------------------------- 初始数据

    @Test
    void 初始数据的行数和脚本开头写的一样() {
        assertThat(db.count("md_dim_def")).isEqualTo(13);
        assertThat(db.count("md_dim_rollup")).isEqualTo(17);
        assertThat(db.count("md_dim_std_value")).isEqualTo(256);
        assertThat(db.count("md_dim_band_scheme")).isEqualTo(20);
        assertThat(db.count("md_dim_band")).isEqualTo(56);
        assertThat(db.count("md_dim_band_member")).isEqualTo(47);
        assertThat(db.count("md_dim_dn_map")).isEqualTo(61);
        assertThat(db.count("md_dim_merge_group")).isEqualTo(6);
        assertThat(db.count("md_dim_theory_weight")).isEqualTo(13);
        assertThat(db.count("md_dim_std_alias")).isZero();
        assertThat(db.count("md_dim_change_log")).isZero();
    }

    @Test
    void 初始数据里的品名和维度都是品类树里真有的_匹配写法和程序算的一样() {
        List<Map<String, Object>> values = db.admin.queryForList("SELECT product_id, dim_id, code, match_key, "
                + "num_value, display_name, status FROM " + db.itName("md_dim_std_value"));
        Map<Long, ProductInfo> infos = new HashMap<>();
        for (Map<String, Object> row : values) {
            long productId = ((Number) row.get("product_id")).longValue();
            long dimId = ((Number) row.get("dim_id")).longValue();
            ProductInfo info = infos.computeIfAbsent(productId, id -> db.categories.product(id).orElse(null));
            assertThat(info).as("品名 " + productId).isNotNull();
            assertThat(info.product().longTail()).as("归口项不维护取值：" + productId).isFalse();
            assertThat(info.template().dims()).as("品名 " + productId + " 的模板有维度 " + dimId)
                    .anyMatch(d -> d.dimId() == dimId);
            String code = (String) row.get("code");
            assertThat(row.get("match_key")).as(code).isEqualTo(SpecKeys.key(code));
            assertThat(row.get("status")).isEqualTo("ENABLED");
            BigDecimal number = (BigDecimal) row.get("num_value");
            if (number != null) {
                assertThat(code).isEqualTo(SpecKeys.plain(number));
                assertThat(row.get("display_name")).as(code).isEqualTo(SpecKeys.display(number));
            }
        }
        // 管材 6 个、板材 7 个品名，加上给了单规格的螺纹钢、H 型钢、角钢、钢筋连接套筒
        assertThat(infos).hasSize(17);

        for (Map<String, Object> row : db.admin.queryForList("SELECT spec_code, match_key FROM "
                + db.itName("md_dim_band_member"))) {
            assertThat(row.get("match_key")).isEqualTo(SpecKeys.key((String) row.get("spec_code")));
        }
        for (Map<String, Object> row : db.admin.queryForList("SELECT spec_code, match_key FROM "
                + db.itName("md_dim_merge_group"))) {
            assertThat(row.get("match_key")).isEqualTo(SpecKeys.key((String) row.get("spec_code")));
        }
        for (Map<String, Object> row : db.admin.queryForList("SELECT model_code, match_key, product_id FROM "
                + db.itName("md_dim_theory_weight"))) {
            assertThat(row.get("match_key")).isEqualTo(SpecKeys.key((String) row.get("model_code")));
            assertThat(db.categories.product(((Number) row.get("product_id")).longValue()).orElseThrow().template()
                    .section()).as("理论重量只给型材").isTrue();
        }
        for (DnEntry entry : db.store.allDnEntries()) {
            assertThat(entry.matchKey()).as(entry.text()).isEqualTo(entry.kind() == DnEntry.Kind.INCH
                    ? SpecKeys.inchKey(entry.text()) : SpecKeys.odKey(entry.numValue()));
        }
        for (Map<String, Object> row : db.admin.queryForList("SELECT product_id, dim_id FROM "
                + db.itName("md_dim_band_scheme"))) {
            long productId = ((Number) row.get("product_id")).longValue();
            long dimId = ((Number) row.get("dim_id")).longValue();
            assertThat(db.categories.product(productId).orElseThrow().template().dims())
                    .as("分段 " + productId + " 的维度 " + dimId).anyMatch(d -> d.dimId() == dimId);
        }
    }

    @Test
    void 初始的对照表_每个公称口径一个标准外径_外径范围在默认容差下不重叠_合并组的成员都在清单里() {
        List<DnEntry> entries = db.store.allDnEntries();
        Map<String, Long> stdOds = new HashMap<>();
        entries.stream().filter(e -> e.kind() == DnEntry.Kind.STD_OD)
                .forEach(e -> stdOds.merge(e.dnCode(), 1L, Long::sum));
        assertThat(stdOds).hasSize(12).containsKeys("DN15", "DN50", "DN200");
        assertThat(stdOds.values()).allMatch(count -> count == 1);
        assertThat(entries.stream().map(DnEntry::dnCode).distinct()).allMatch(stdOds::containsKey);
        com.sdp.masterdata.dimension.DimensionRules.outerDiametersApart(entries, new BigDecimal("0.5"));

        List<MergeGroup> groups = db.store.mergeGroupsOf(DimDef.SpecNorm.SQUARE_TUBE);
        assertThat(groups).extracting(MergeGroup::name).containsExactly("20*40/30*30", "40*60/50*50", "40*80/60*60");
        List<StdValue> squareSpecs = db.directory.stdValues(SQUARE_TUBE, "SPEC");
        for (MergeGroup group : groups) {
            assertThat(squareSpecs.stream().map(StdValue::code)).containsAll(group.members());
        }
    }

    // ---------------------------------------------------------------- 五个模板的维度定义和披露层级路径

    @Test
    void 五个模板的维度定义_管材和板材不分段按实际取值_建材型材其他品类分段() {
        List<TemplateDimensions> templates = db.admins.templates();
        assertThat(templates).extracting(t -> t.template().code())
                .containsExactly("CONSTRUCTION", "PLATE", "PIPE", "SECTION", "OTHER");
        Map<String, TemplateDimensions> byCode = new HashMap<>();
        templates.forEach(t -> byCode.put(t.template().code(), t));

        for (String code : List.of("PLATE", "PIPE")) {
            assertThat(byCode.get(code).defs()).as(code).isNotEmpty()
                    .allMatch(d -> d.discloseMode() == DimDef.DiscloseMode.ACTUAL);
        }
        for (String code : List.of("CONSTRUCTION", "SECTION", "OTHER")) {
            assertThat(byCode.get(code).defs()).as(code).isNotEmpty()
                    .allMatch(d -> d.discloseMode() == DimDef.DiscloseMode.BANDED);
        }
        // 每个模板的每个维度都有一行默认的定义
        for (TemplateDimensions t : templates) {
            assertThat(t.template().dims()).allSatisfy(dim -> assertThat(t.defs())
                    .anyMatch(d -> d.dimId() == dim.dimId() && d.productId() == 0));
        }
        // 管材的规格：默认按外径，焊管、镀锌管按公称口径，三个方矩管品名按边长
        List<DimDef> pipe = byCode.get("PIPE").defs();
        assertThat(pipe.get(0).productId()).isZero();
        assertThat(pipe.get(0).specNorm()).isEqualTo(DimDef.SpecNorm.OUTER_DIAMETER);
        assertThat(pipe.stream().filter(d -> d.specNorm() == DimDef.SpecNorm.NOMINAL_DN).map(DimDef::productId))
                .containsExactly(WELDED_PIPE, GALVANIZED_PIPE);
        assertThat(pipe.stream().filter(d -> d.specNorm() == DimDef.SpecNorm.SQUARE_TUBE).map(DimDef::productId))
                .containsExactly(SQUARE_TUBE, 700505L, 700506L);
        // 板材：厚度修约到两位、宽度到整数；型材的第二维度按品名配置
        List<DimDef> plate = byCode.get("PLATE").defs();
        assertThat(plate).extracting(DimDef::roundScale).containsExactly(2, 0);
        assertThat(plate).extracting(DimDef::otherLabel).containsExactly("其他厚度", "其他宽度");
        assertThat(byCode.get("SECTION").defs().get(1).valueSource()).isEqualTo(DimDef.ValueSource.PRODUCT_DIM2);
        assertThat(byCode.get("SECTION").defs().get(1).blankLabel()).isEqualTo("未分段");

        // 管材、板材的品名没有分段；型材、建材的有
        for (long productId : List.of(WELDED_PIPE, SEAMLESS_PIPE, SQUARE_TUBE, HOT_COIL)) {
            assertThat(db.store.activeSchemesOf(productId)).as("品名 " + productId).isEmpty();
        }
        assertThat(db.store.activeSchemesOf(REBAR)).hasSize(1);
        assertThat(db.store.activeSchemesOf(H_BEAM)).hasSize(2);
    }

    @Test
    void 披露层级路径_照PRD第3点2节_型材有一级是两个并存的层级() {
        assertThat(db.directory.rollup(7103)).extracting(RollupLevel::levelNo, RollupLevel::dim1Grain,
                RollupLevel::dim2Grain).containsExactly(
                        org.assertj.core.groups.Tuple.tuple(1, Grain.VALUE, Grain.VALUE),
                        org.assertj.core.groups.Tuple.tuple(2, Grain.VALUE, Grain.ALL),
                        org.assertj.core.groups.Tuple.tuple(3, Grain.ALL, Grain.ALL));
        assertThat(db.directory.rollup(7102)).extracting(RollupLevel::dim1Grain, RollupLevel::dim2Grain)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(Grain.VALUE, Grain.VALUE),
                        org.assertj.core.groups.Tuple.tuple(Grain.VALUE, Grain.ALL),
                        org.assertj.core.groups.Tuple.tuple(Grain.ALL, Grain.ALL));
        for (long template : List.of(7101L, 7105L)) {
            assertThat(db.directory.rollup(template)).extracting(RollupLevel::dim1Grain, RollupLevel::dim2Grain)
                    .containsExactly(org.assertj.core.groups.Tuple.tuple(Grain.VALUE, Grain.NONE),
                            org.assertj.core.groups.Tuple.tuple(Grain.BAND, Grain.NONE),
                            org.assertj.core.groups.Tuple.tuple(Grain.ALL, Grain.NONE));
        }
        List<RollupLevel> section = db.directory.rollup(7104);
        assertThat(section).extracting(RollupLevel::levelNo, RollupLevel::branchNo, RollupLevel::dim1Grain,
                RollupLevel::dim2Grain).containsExactly(
                        org.assertj.core.groups.Tuple.tuple(1, 1, Grain.VALUE, Grain.BAND),
                        org.assertj.core.groups.Tuple.tuple(2, 1, Grain.VALUE, Grain.ALL),
                        org.assertj.core.groups.Tuple.tuple(2, 2, Grain.BAND, Grain.BAND),
                        org.assertj.core.groups.Tuple.tuple(3, 1, Grain.BAND, Grain.ALL),
                        org.assertj.core.groups.Tuple.tuple(4, 1, Grain.ALL, Grain.ALL));
        // 每个模板的最后一级都是品名
        for (TemplateDimensions t : db.admins.templates()) {
            RollupLevel last = t.rollup().get(t.rollup().size() - 1);
            assertThat(last.dim1Grain()).as(t.template().code()).isEqualTo(Grain.ALL);
            assertThat(last.label()).isEqualTo("品名");
        }
        assertThat(db.directory.rollup(1)).isEmpty();
    }

    // ---------------------------------------------------------------- 规格归一

    @Test
    void 规格归一_和原型对同一批写法的结果逐行一样() throws IOException {
        List<String> lines = Files.readAllLines(
                DimensionItDb.ENV.repoRoot().resolve("docs/dev/acceptance/T-M1-02/norm-vectors.tsv"),
                StandardCharsets.UTF_8);
        List<String> different = new ArrayList<>();
        int compared = 0;
        for (String line : lines) {
            if (line.startsWith("#") || line.isBlank()) {
                continue;
            }
            String[] cells = line.split("\t", -1);
            assertThat(cells).as(line).hasSize(6);
            Long productId = PRODUCT_IDS.get(cells[0]);
            assertThat(productId).as("品名 " + cells[0]).isNotNull();
            NormalizedSpec got = normalize(productId, cells[1]);
            String actual = String.join("\t", cells[0], cells[1], got.pending() ? "1" : "0",
                    got.pending() ? "" : got.dim1().label(), got.pending() ? "" : got.dim2().label(),
                    !got.pending() && got.hasUnlistedValue() ? "1" : "0");
            if (!actual.equals(line)) {
                different.add("原型：" + line + "\n后端：" + actual);
            }
            assertThat(got.steps().isEmpty() && !got.pending()).as(line + " 归一成了要有步骤").isFalse();
            compared++;
        }
        assertThat(compared).as("对照用例的条数").isEqualTo(90);
        assertThat(different).as("和原型不一样的").isEmpty();
    }

    @Test
    void 方矩管_小边在前_合并组里的规格对上游是一行_记着合并以前的规格() {
        NormalizedSpec a = normalize(SQUARE_TUBE, "100*50*2.75");
        NormalizedSpec b = normalize(SQUARE_TUBE, "50×100×2.75");
        assertThat(a.pending()).isFalse();
        assertThat(a.specCode()).isEqualTo("50*100");
        assertThat(a.dim1().valueId()).isEqualTo(b.dim1().valueId());
        assertThat(a.mergeGroup()).isNull();
        assertThat(a.dim2().code()).isEqualTo("2.75");
        assertThat(a.dim2().kind()).isEqualTo(Kind.MATCHED);

        NormalizedSpec merged = normalize(SQUARE_TUBE, "80*40*2.5");
        NormalizedSpec other = normalize(SQUARE_TUBE, "60*60*2.5");
        assertThat(merged.specCode()).isEqualTo("40*80");
        assertThat(other.specCode()).isEqualTo("60*60");
        assertThat(merged.mergeGroup()).isEqualTo("40*80/60*60").isEqualTo(other.mergeGroup());
        assertThat(merged.dim1().label()).isEqualTo("40*80/60*60").isEqualTo(other.dim1().label());

        NormalizedSpec unknown = normalize(SQUARE_TUBE, "45*95*3.0");
        assertThat(unknown.pending()).isTrue();
        assertThat(unknown.pendingReason()).contains("45*95").contains("待归一");
        assertThat(unknown.dim1()).isNull();
        assertThat(unknown.dim2()).isNull();
    }

    @Test
    void 焊管_外径和英制俗称按对照表归到公称口径_带出标准外径_既像公称口径又像外径的不自动归() {
        for (String raw : new String[] {"DN50*3.5", "60.3*3.5", "60*3.5", "59.5*3.5", "2寸*3.5", "2\"*3.5",
                "2英寸*3.5", "Φ60.3*3.5", "60.6*3.5"}) {
            NormalizedSpec got = normalize(WELDED_PIPE, raw);
            assertThat(got.pending()).as(raw).isFalse();
            assertThat(got.specCode()).as(raw).isEqualTo("DN50");
            assertThat(got.stdOuterDiameter()).as(raw).isEqualByComparingTo("60.3");
            assertThat(got.dim2().label()).as(raw).isEqualTo("3.5");
        }
        // 20 是 DN15 的一种外径写法，也是 DN20 的数值
        NormalizedSpec ambiguous = normalize(WELDED_PIPE, "20*2.5");
        assertThat(ambiguous.pending()).isTrue();
        assertThat(ambiguous.pendingReason()).contains("DN20").contains("DN15");
        // 写明了是外径的不算有歧义
        assertThat(normalize(WELDED_PIPE, "Φ20*2.5").specCode()).isEqualTo("DN15");
        // 对照表里有、这个品名的清单里没有的公称口径：镀锌管没有 DN200
        assertThat(normalize(WELDED_PIPE, "DN200*4.0").pending()).isFalse();
        assertThat(normalize(GALVANIZED_PIPE, "DN200*4.0").pending()).isTrue();
        assertThat(normalize(WELDED_PIPE, "").pending()).isTrue();
        assertThat(normalize(WELDED_PIPE, null).pending()).isTrue();
    }

    @Test
    void 外径匹配容差是参数_调小以后原来对得上的外径对不上了() {
        try {
            assertThat(normalize(WELDED_PIPE, "60.6*3.5").specCode()).isEqualTo("DN50");
            db.tolerance = new BigDecimal("0.1");
            assertThat(normalize(WELDED_PIPE, "60.6*3.5").pending()).isTrue();
            // 对照表里登记过的外径写法不受影响
            assertThat(normalize(WELDED_PIPE, "60*3.5").specCode()).isEqualTo("DN50");
            db.tolerance = new BigDecimal("1");
            assertThat(normalize(WELDED_PIPE, "61.2*3.5").specCode()).isEqualTo("DN50");
        } finally {
            db.tolerance = new BigDecimal("0.5");
        }
    }

    @Test
    void 数值取值_修约以后精确匹配_不就近归并_不在表里的归其他并提示_没填的归未填() {
        NormalizedSpec exact = normalize(HOT_COIL, "2.750*1250.0*C");
        assertThat(exact.dim1().label()).isEqualTo("2.75");
        assertThat(exact.dim1().kind()).isEqualTo(Kind.MATCHED);
        assertThat(exact.dim2().label()).isEqualTo("1250");
        assertThat(exact.extra()).isEqualTo("卷");
        assertThat(exact.hasUnlistedValue()).isFalse();

        // 2.8 离 2.75 很近，也不归过去（PV-110）
        NormalizedSpec near = normalize(HOT_COIL, "2.8*1250*C");
        assertThat(near.pending()).isFalse();
        assertThat(near.dim1().kind()).isEqualTo(Kind.OTHER);
        assertThat(near.dim1().label()).isEqualTo("其他厚度");
        assertThat(near.dim1().valueId()).isNull();
        assertThat(near.dim1().hint()).isEqualTo(NormalizedSpec.HINT_VALUE_UNLISTED);
        assertThat(near.hasUnlistedValue()).isTrue();
        // 宽度修约到整数：1250.4 是 1250
        assertThat(normalize(HOT_COIL, "2.75*1250.4*C").dim2().label()).isEqualTo("1250");
        assertThat(normalize(HOT_COIL, "2.75*1251*C").dim2().kind()).isEqualTo(Kind.OTHER);

        NormalizedSpec blank = normalize(HOT_COIL, "2.75");
        assertThat(blank.dim2().kind()).isEqualTo(Kind.BLANK);
        assertThat(blank.dim2().label()).isEqualTo("未填宽度");
        assertThat(blank.dim2().hint()).isEqualTo(NormalizedSpec.HINT_UNBANDED);
        assertThat(normalize(HOT_COIL, "4.75*1800*6000").extra()).isEqualTo("定尺 6000");
    }

    @Test
    void 建材和型材_规格和清单精确匹配并落到规格段_清单以外的按原写法保留只到规格段() {
        NormalizedSpec rebar = normalize(REBAR, "φ25");
        assertThat(rebar.pending()).isFalse();
        assertThat(rebar.dim1().kind()).isEqualTo(Kind.MATCHED);
        assertThat(rebar.specCode()).isEqualTo("Φ25");
        assertThat(rebar.dim1().bandName()).isEqualTo("Φ16–25");
        assertThat(rebar.dim2()).isNull();
        // 只写了一个数的按直径的写法再对一次
        assertThat(normalize(REBAR, "25").specCode()).isEqualTo("Φ25");
        assertThat(normalize(REBAR, "25mm").specCode()).isEqualTo("Φ25");

        NormalizedSpec unlisted = normalize(REBAR, "Φ50");
        assertThat(unlisted.pending()).isFalse();
        assertThat(unlisted.dim1().kind()).isEqualTo(Kind.UNLISTED);
        assertThat(unlisted.dim1().label()).isEqualTo("Φ50");
        assertThat(unlisted.specCode()).isNull();
        // 螺纹钢的规格段是把规格逐个归进去的，清单以外的规格落不到任何一段
        assertThat(unlisted.dim1().bandName()).isNull();

        NormalizedSpec beam = normalize(H_BEAM, "hw200x200");
        assertThat(beam.specCode()).isEqualTo("HW200×200");
        assertThat(beam.dim1().bandName()).isEqualTo("HW 系列");
        assertThat(normalize(ANGLE, "∠50×5").dim1().bandName()).isEqualTo("边宽 75 以下");
        assertThat(normalize(COUPLER, "Φ25").dim1().bandName()).isEqualTo("Φ25–32");

        // 工字钢没有单规格的清单，规格段按分段点：型号里的第一个数
        NormalizedSpec iBeam = normalize(I_BEAM, "20a");
        assertThat(iBeam.dim1().kind()).isEqualTo(Kind.UNLISTED);
        assertThat(iBeam.dim1().bandName()).isEqualTo("10#–25#");
        assertThat(normalize(I_BEAM, "32a").dim1().bandName()).isEqualTo("28#–63#");
    }

    // ---------------------------------------------------------------- 型材的第二维度、理论重量

    @Test
    void 公斤段按实际单重除以理论单重的比值归段_理论重量表里没有的型号和没报的归未分段() {
        ProductDimensions iBeam = db.directory.product(I_BEAM).orElseThrow();
        assertThat(iBeam.theoryWeight("20a")).hasValueSatisfying(w -> assertThat(w).isEqualByComparingTo("27.929"));
        assertThat(db.directory.theoryWeight(I_BEAM, " 20A ")).isPresent();
        assertThat(db.directory.theoryWeight(I_BEAM, "63c")).isEmpty();
        assertThat(db.directory.theoryWeight(REBAR, "Φ25")).isEmpty();
        assertThat(db.directory.theoryWeight(1, "20a")).isEmpty();

        // 27.929 × 0.97 = 27.09113：刚好够 97% 的归“97% 以上”（左闭右开）
        Dim2Band top = iBeam.dim2Band("20a", new BigDecimal("27.09113"), null).orElseThrow();
        assertThat(top.unbanded()).isFalse();
        assertThat(top.bandName()).isEqualTo("理重 97% 以上");
        assertThat(top.ratio()).isEqualByComparingTo("0.97");
        assertThat(iBeam.dim2Band("20a", new BigDecimal("27.0"), null).orElseThrow().bandName())
                .isEqualTo("理重 95%–97%");
        assertThat(iBeam.dim2Band("20a", new BigDecimal("26.0"), null).orElseThrow().bandName())
                .isEqualTo("理重 92%–95%");
        assertThat(iBeam.dim2Band("20a", new BigDecimal("25.0"), null).orElseThrow().bandName())
                .isEqualTo("理重 92% 以下");

        Dim2Band noTheory = iBeam.dim2Band("63c", new BigDecimal("120"), null).orElseThrow();
        assertThat(noTheory.unbanded()).isTrue();
        assertThat(noTheory.bandName()).isEqualTo("未分段");
        assertThat(noTheory.hint()).isEqualTo(NormalizedSpec.HINT_UNBANDED);
        assertThat(iBeam.dim2Band("20a", null, null).orElseThrow().unbanded()).isTrue();
        assertThat(iBeam.dim2Band("20a", new BigDecimal("-1"), null).orElseThrow().unbanded()).isTrue();
    }

    @Test
    void 负差段按负差率的分段点归段_没有配置第二维度的品名没有第二维度的段() {
        ProductDimensions hBeam = db.directory.product(H_BEAM).orElseThrow();
        assertThat(hBeam.dim2Band("HW200×200", new BigDecimal("2.9"), null).orElseThrow().bandName())
                .isEqualTo("3% 以内");
        assertThat(hBeam.dim2Band("HW200×200", new BigDecimal("3"), null).orElseThrow().bandName())
                .isEqualTo("3%–5%");
        assertThat(hBeam.dim2Band("HW200×200", new BigDecimal("5"), null).orElseThrow().bandName())
                .isEqualTo("5%–8%");
        assertThat(hBeam.dim2Band("HW200×200", new BigDecimal("12"), null).orElseThrow().bandName())
                .isEqualTo("8% 以上");
        assertThat(hBeam.dim2Band("HW200×200", null, null).orElseThrow().bandName()).isEqualTo("未分段");

        assertThat(db.directory.product(REBAR).orElseThrow().dim2Band("Φ25", BigDecimal.ONE, null)).isEmpty();
        assertThat(db.directory.product(WELDED_PIPE).orElseThrow().dim2Band("DN50", BigDecimal.ONE, null)).isEmpty();
    }

    // ---------------------------------------------------------------- 查询入口和页面查询

    @Test
    void 一个品名的维度一次读出来_标准取值按排序号_品名不存在是空的() {
        ProductDimensions pipe = db.directory.product(WELDED_PIPE).orElseThrow();
        assertThat(pipe.productId()).isEqualTo(WELDED_PIPE);
        assertThat(pipe.dims()).extracting(d -> d.dim().dimCode()).containsExactly("SPEC", "WALL_THICKNESS");
        DimView spec = pipe.dim("SPEC").orElseThrow();
        assertThat(spec.def().specNorm()).isEqualTo(DimDef.SpecNorm.NOMINAL_DN);
        assertThat(spec.def().productId()).as("用的是这个品名另有的那一行定义").isEqualTo(WELDED_PIPE);
        assertThat(spec.scheme()).isEmpty();
        assertThat(pipe.stdValues("SPEC")).extracting(StdValue::code).startsWith("DN15", "DN20", "DN25")
                .endsWith("DN150", "DN200").hasSize(12);
        assertThat(pipe.stdValues("WALL_THICKNESS")).extracting(StdValue::displayName)
                .containsExactly("2.0", "2.5", "2.75", "3.0", "3.25", "3.5", "3.75", "4.0", "4.5");
        assertThat(pipe.stdValues("NOT_A_DIM")).isEmpty();
        assertThat(pipe.dnEntries()).hasSize(61);
        assertThat(pipe.mergeGroups()).isEmpty();
        assertThat(pipe.theoryWeights()).isEmpty();
        assertThat(pipe.tolerance()).isEqualByComparingTo("0.5");

        ProductDimensions square = db.directory.product(SQUARE_TUBE).orElseThrow();
        assertThat(square.mergeGroups()).hasSize(3);
        assertThat(square.dnEntries()).isEmpty();
        assertThat(square.mergeGroupOf("60×60")).map(MergeGroup::name).contains("40*80/60*60");
        assertThat(square.mergeGroupOf("50*100")).isEmpty();

        ProductDimensions rebar = db.directory.product(REBAR).orElseThrow();
        BandScheme scheme = rebar.dim("SPEC").orElseThrow().scheme().orElseThrow();
        assertThat(scheme.kind()).isEqualTo(BandScheme.Kind.GROUP);
        assertThat(scheme.versionNo()).isEqualTo(1);
        assertThat(scheme.active()).isTrue();
        assertThat(scheme.bands()).extracting(BandScheme.Band::name).containsExactly("Φ12–14", "Φ16–25", "Φ28–40");
        assertThat(scheme.bands().get(0).members()).containsExactly("Φ12", "Φ14");

        assertThat(db.directory.product(1)).isEmpty();
        assertThat(db.directory.stdValues(1, "SPEC")).isEmpty();
        assertThat(db.directory.normalize(1, "DN50", 0)).isEmpty();
        // 归口项查得到，只是没有取值
        assertThat(db.directory.stdValues(LONG_TAIL, "SPEC")).isEmpty();
    }

    @Test
    void 页面查询_归一规则一次给全_试一试不改数据_品名不存在和写法不对有明确的错误码() {
        NormRules rules = db.admins.normRules();
        assertThat(rules.tolerance()).isEqualByComparingTo("0.5");
        assertThat(rules.dnEntries()).hasSize(61);
        assertThat(rules.dnEntries().get(0).dnCode()).isEqualTo("DN15");
        assertThat(rules.dnEntries().get(0).kind()).isEqualTo(DnEntry.Kind.STD_OD);
        assertThat(rules.mergeGroups()).hasSize(3);
        assertThat(rules.families()).extracting(DimDef::productId)
                .containsExactly(WELDED_PIPE, GALVANIZED_PIPE, SQUARE_TUBE, 700505L, 700506L);

        NormalizedSpec trial = db.admins.trial(WELDED_PIPE, " 2寸*3.5 ");
        assertThat(trial.specCode()).isEqualTo("DN50");
        assertThat(trial.steps()).isNotEmpty();
        assertThat(db.admins.product(SQUARE_TUBE).productId()).isEqualTo(SQUARE_TUBE);

        assertThatThrownBy(() -> db.admins.product(1)).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CategoryErrorCode.PRODUCT_NOT_FOUND));
        assertThatThrownBy(() -> db.admins.trial(1, "DN50")).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CategoryErrorCode.PRODUCT_NOT_FOUND));
        for (String bad : new String[] {null, "", "  ", "5".repeat(101)}) {
            assertThatThrownBy(() -> db.admins.trial(WELDED_PIPE, bad)).isInstanceOfSatisfying(BizException.class,
                    e -> assertThat(e.errorCode()).isEqualTo(DimensionErrorCode.CHANGE_INVALID));
        }
        assertThat(db.admins.changeLogs(null, 20).items()).isEmpty();
        assertThat(db.count("md_dim_change_log")).isZero();
        assertThat(db.audit.rows()).isEmpty();
    }
}
