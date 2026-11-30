package com.sdp.masterdata.dimension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.error.ErrorCode;
import com.sdp.masterdata.dimension.DimDef.DiscloseMode;
import com.sdp.masterdata.dimension.DimDef.SpecNorm;
import com.sdp.masterdata.dimension.DimDef.ValueSource;
import com.sdp.masterdata.dimension.DimensionChange.BandDraft;
import com.sdp.masterdata.dimension.DimensionRules.ValueDraft;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/**
 * 统计维度、分段与取值表的规则，一条规则一组用例；每个不允许的改动都要报对应的错误码。
 */
class DimensionRulesTest {

    private static final DimDef THICKNESS = new DimDef(71021, 0, DiscloseMode.ACTUAL, ValueSource.VALUE_TABLE,
            SpecNorm.NUMERIC, 2, "其他厚度", null);
    private static final DimDef WIDTH = new DimDef(71022, 0, DiscloseMode.ACTUAL, ValueSource.VALUE_TABLE,
            SpecNorm.NUMERIC, 0, "其他宽度", "未填宽度");
    private static final DimDef SQUARE = new DimDef(71031, 700504, DiscloseMode.ACTUAL, ValueSource.SPEC_LIST,
            SpecNorm.SQUARE_TUBE, null, null, null);
    private static final DimDef DN = new DimDef(71031, 700501, DiscloseMode.ACTUAL, ValueSource.SPEC_LIST,
            SpecNorm.NOMINAL_DN, null, null, null);
    private static final DimDef OD = new DimDef(71031, 0, DiscloseMode.ACTUAL, ValueSource.SPEC_LIST,
            SpecNorm.OUTER_DIAMETER, null, null, null);
    private static final DimDef EXACT = new DimDef(71011, 0, DiscloseMode.BANDED, ValueSource.SPEC_LIST,
            SpecNorm.EXACT, null, null, null);
    private static final DimDef DIM2 = new DimDef(71042, 0, DiscloseMode.BANDED, ValueSource.PRODUCT_DIM2,
            SpecNorm.NONE, null, null, "未分段");

    private static void assertCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    private static DnEntry od(String dn, DnEntry.Kind kind, String value) {
        BigDecimal number = new BigDecimal(value);
        return new DnEntry(0, dn, kind, SpecKeys.odKey(number), value, number);
    }

    // ---------------------------------------------------------------- 标准规格和标准取值的写法

    @Test
    void 数值取值_是正数_小数位不超过维度的修约精度_标准写法去掉末尾的零() {
        ValueDraft draft = DimensionRules.valueDraft(THICKNESS, " 2.0 ", null);
        assertThat(draft.code()).isEqualTo("2");
        assertThat(draft.matchKey()).isEqualTo("2");
        assertThat(draft.numValue()).isEqualByComparingTo("2");
        assertThat(draft.displayName()).isEqualTo("2.0");
        assertThat(DimensionRules.valueDraft(THICKNESS, "2.75", null).displayName()).isEqualTo("2.75");
        assertThat(DimensionRules.valueDraft(WIDTH, "1250", null).displayName()).isEqualTo("1250");
        assertThat(DimensionRules.valueDraft(WIDTH, "1250", " 1250 宽 ").displayName()).isEqualTo("1250 宽");

        for (String bad : new String[] {null, "", "abc", "-2", "0", "0.0", "2.5mm", "1e3", "2,5", "2.755"}) {
            assertCode(() -> DimensionRules.valueDraft(THICKNESS, bad, null), DimensionErrorCode.CHANGE_INVALID);
        }
        // 宽度修约到整数：带小数的不能入表
        assertCode(() -> DimensionRules.valueDraft(WIDTH, "1250.5", null), DimensionErrorCode.CHANGE_INVALID);
        assertCode(() -> DimensionRules.valueDraft(WIDTH, "1250", "宽".repeat(65)), DimensionErrorCode.CHANGE_INVALID);
    }

    @Test
    void 方矩管的规格_小边在前() {
        assertThat(DimensionRules.valueDraft(SQUARE, "100*50", null).code()).isEqualTo("50*100");
        assertThat(DimensionRules.valueDraft(SQUARE, "50×100", null).code()).isEqualTo("50*100");
        assertThat(DimensionRules.valueDraft(SQUARE, "60x60", null).code()).isEqualTo("60*60");
        assertThat(DimensionRules.squareSpec(" 80 X 40 ")).isEqualTo("40*80");
        assertThat(DimensionRules.squareSpec("37.5*50")).isEqualTo("37.5*50");

        for (String bad : new String[] {null, "", "50", "50*100*2.75", "50*", "a*b", "0*50", "50/100"}) {
            assertCode(() -> DimensionRules.squareSpec(bad), DimensionErrorCode.CHANGE_INVALID);
        }
    }

    @Test
    void 公称口径写成DN加数字_外径写成直径符号加数字() {
        assertThat(DimensionRules.valueDraft(DN, "dn50", null).code()).isEqualTo("DN50");
        assertThat(DimensionRules.dnCode(" DN 250 ")).isEqualTo("DN250");
        for (String bad : new String[] {null, "", "50", "DN", "DN5.5", "DN50*3.5", "2寸"}) {
            assertCode(() -> DimensionRules.dnCode(bad), DimensionErrorCode.CHANGE_INVALID);
        }

        assertThat(DimensionRules.valueDraft(OD, "φ108", null).code()).isEqualTo("Φ108");
        assertThat(DimensionRules.valueDraft(OD, "108", null).code()).isEqualTo("Φ108");
        assertThat(DimensionRules.valueDraft(OD, "Φ60.30", null).code()).isEqualTo("Φ60.3");
        for (String bad : new String[] {null, "", "Φ", "外径108", "Φ108*4.5", "DN50"}) {
            assertCode(() -> DimensionRules.valueDraft(OD, bad, null), DimensionErrorCode.CHANGE_INVALID);
        }
    }

    @Test
    void 别的规格是不超过64个字的文字_保留原来的写法() {
        ValueDraft draft = DimensionRules.valueDraft(EXACT, " HW200×200 ", null);
        assertThat(draft.code()).isEqualTo("HW200×200");
        assertThat(draft.matchKey()).isEqualTo("HW200*200");
        assertThat(draft.numValue()).isNull();
        assertThat(draft.displayName()).isEqualTo("HW200×200");

        for (String bad : new String[] {null, "", "   ", "Φ".repeat(65), "Φ12\nΦ14"}) {
            assertCode(() -> DimensionRules.valueDraft(EXACT, bad, null), DimensionErrorCode.CHANGE_INVALID);
        }
    }

    @Test
    void 取值不在清单和取值表里维护的维度_不能新增取值() {
        assertCode(() -> DimensionRules.valueDraft(DIM2, "理重 97% 以上", null),
                DimensionErrorCode.VALUE_SOURCE_NOT_LISTED);
        for (ValueSource source : new ValueSource[] {ValueSource.MATERIAL_DICT, ValueSource.MILL_BRAND_DICT}) {
            DimDef def = new DimDef(1, 0, DiscloseMode.ACTUAL, source, SpecNorm.NONE, null, null, null);
            assertCode(() -> DimensionRules.valueDraft(def, "Q235B", null), DimensionErrorCode.VALUE_SOURCE_NOT_LISTED);
        }
        assertThat(ValueSource.SPEC_LIST.listed()).isTrue();
        assertThat(ValueSource.VALUE_TABLE.listed()).isTrue();
        assertThat(ValueSource.PRODUCT_DIM2.listed()).isFalse();
    }

    @Test
    void 别名不能为空_不超过64个字_企业标识不能是负数() {
        assertThat(DimensionRules.aliasText(" 2寸管 ")).isEqualTo("2寸管");
        for (String bad : new String[] {null, "", "  ", "写".repeat(65), "a\tb"}) {
            assertCode(() -> DimensionRules.aliasText(bad), DimensionErrorCode.CHANGE_INVALID);
        }
        assertThat(DimensionRules.enterpriseScope(0)).isZero();
        assertThat(DimensionRules.enterpriseScope(9590101)).isEqualTo(9590101);
        assertCode(() -> DimensionRules.enterpriseScope(-1), DimensionErrorCode.CHANGE_INVALID);
    }

    // ---------------------------------------------------------------- 规格合并组（MD-37）

    @Test
    void 合并组_至少两个规格_不重复_最多二十个_按两边之和排() {
        assertThat(DimensionRules.groupMembers(SpecNorm.SQUARE_TUBE, List.of("60*60", "80*40")))
                .containsExactly("40*80", "60*60");
        assertThat(DimensionRules.groupMembers(SpecNorm.SQUARE_TUBE, List.of("50*50", "40*60", "30*70")))
                .containsExactly("30*70", "40*60", "50*50");

        assertCode(() -> DimensionRules.groupMembers(SpecNorm.SQUARE_TUBE, List.of("40*80")),
                DimensionErrorCode.MERGE_GROUP_INVALID);
        assertCode(() -> DimensionRules.groupMembers(SpecNorm.SQUARE_TUBE, List.of()),
                DimensionErrorCode.MERGE_GROUP_INVALID);
        // 写法不一样、其实是同一个规格的也算重复
        assertCode(() -> DimensionRules.groupMembers(SpecNorm.SQUARE_TUBE, List.of("40*80", "80×40")),
                DimensionErrorCode.MERGE_GROUP_INVALID);
        assertCode(() -> DimensionRules.groupMembers(SpecNorm.SQUARE_TUBE, List.of("40*80", "DN50")),
                DimensionErrorCode.CHANGE_INVALID);
        List<String> tooMany = new ArrayList<>();
        for (int i = 0; i <= DimensionRules.MAX_GROUP_MEMBERS; i++) {
            tooMany.add((10 + i) + "*" + (100 - i));
        }
        assertCode(() -> DimensionRules.groupMembers(SpecNorm.SQUARE_TUBE, tooMany),
                DimensionErrorCode.MERGE_GROUP_INVALID);
        assertThatCode(() -> DimensionRules.groupMembers(SpecNorm.SQUARE_TUBE,
                tooMany.subList(0, DimensionRules.MAX_GROUP_MEMBERS))).doesNotThrowAnyException();
    }

    @Test
    void 只有方矩管这一族有合并组() {
        for (SpecNorm family : SpecNorm.values()) {
            assertThat(family.mergeable()).as(family.name()).isEqualTo(family == SpecNorm.SQUARE_TUBE);
            if (!family.mergeable()) {
                assertCode(() -> DimensionRules.groupMembers(family, List.of("40*80", "60*60")),
                        DimensionErrorCode.MERGE_GROUP_INVALID);
            }
        }
        assertCode(() -> DimensionRules.groupMembers(null, List.of("40*80", "60*60")),
                DimensionErrorCode.MERGE_GROUP_INVALID);
    }

    // ---------------------------------------------------------------- 公称口径与外径对照表、容差（MD-38）

    @Test
    void 外径是正数不超过三位小数_叫法要带寸分或引号_容差在零到十之间() {
        assertThat(DimensionRules.outerDiameter(" 60.30 ")).isEqualByComparingTo("60.3");
        for (String bad : new String[] {null, "", "0", "-60", "60.3333", "Φ60", "2寸"}) {
            assertCode(() -> DimensionRules.outerDiameter(bad), DimensionErrorCode.CHANGE_INVALID);
        }

        assertThat(DimensionRules.inchName(" 2寸 ")).isEqualTo("2寸");
        assertThat(DimensionRules.inchName("1 1/2\"")).isEqualTo("1 1/2\"");
        assertThat(DimensionRules.inchName("4分")).isEqualTo("4分");
        assertThat(DimensionRules.inchName("2英寸")).isEqualTo("2英寸");
        for (String bad : new String[] {null, "", "60.3", "DN50", "2寸*3.5", "dn2寸", "寸".repeat(33)}) {
            assertCode(() -> DimensionRules.inchName(bad), DimensionErrorCode.CHANGE_INVALID);
        }

        assertThat(DimensionRules.tolerance(new BigDecimal("0"))).isEqualByComparingTo("0");
        assertThat(DimensionRules.tolerance(new BigDecimal("0.50"))).isEqualByComparingTo("0.5");
        assertThat(DimensionRules.tolerance(new BigDecimal("10"))).isEqualByComparingTo("10");
        for (String bad : new String[] {"-0.1", "10.01", "0.555"}) {
            assertCode(() -> DimensionRules.tolerance(new BigDecimal(bad)), DimensionErrorCode.CHANGE_INVALID);
        }
        assertCode(() -> DimensionRules.tolerance(null), DimensionErrorCode.CHANGE_INVALID);
    }

    @Test
    void 不同公称口径的外径范围不能重叠_同一个公称口径的几个外径靠得多近都可以() {
        List<DnEntry> entries = List.of(od("DN15", DnEntry.Kind.STD_OD, "21.3"), od("DN15", DnEntry.Kind.OD, "21"),
                od("DN15", DnEntry.Kind.OD, "20"), od("DN20", DnEntry.Kind.STD_OD, "26.9"),
                od("DN20", DnEntry.Kind.OD, "26.8"),
                new DnEntry(0, "DN15", DnEntry.Kind.INCH, "IN:4分", "4分", null));

        assertThatCode(() -> DimensionRules.outerDiametersApart(entries, new BigDecimal("0.5")))
                .doesNotThrowAnyException();
        // DN15 的 21.3 和 DN20 的 26.8 相差 5.5：容差 2.75 时两个范围刚好碰上（21.3+2.75 = 26.8-2.75），算重叠
        assertCode(() -> DimensionRules.outerDiametersApart(entries, new BigDecimal("2.75")),
                DimensionErrorCode.DN_OD_OVERLAP);
        assertThatCode(() -> DimensionRules.outerDiametersApart(entries, new BigDecimal("2.74")))
                .doesNotThrowAnyException();

        List<DnEntry> withNew = new ArrayList<>(entries);
        withNew.add(od("DN20", DnEntry.Kind.OD, "22"));
        assertCode(() -> DimensionRules.outerDiametersApart(withNew, new BigDecimal("0.5")),
                DimensionErrorCode.DN_OD_OVERLAP);
        assertThatCode(() -> DimensionRules.outerDiametersApart(withNew, new BigDecimal("0.3")))
                .doesNotThrowAnyException();
        // 容差是 0 时，只有完全相同的外径才冲突
        List<DnEntry> same = List.of(od("DN15", DnEntry.Kind.STD_OD, "21.3"), od("DN20", DnEntry.Kind.OD, "21.3"));
        assertCode(() -> DimensionRules.outerDiametersApart(same, BigDecimal.ZERO), DimensionErrorCode.DN_OD_OVERLAP);
    }

    // ---------------------------------------------------------------- 分段（PV-79）

    private static BandDraft cut(String name, String lower) {
        return new BandDraft(name, lower == null ? null : new BigDecimal(lower), List.of());
    }

    private static BandDraft group(String name, String... members) {
        return new BandDraft(name, null, List.of(members));
    }

    @Test
    void 数值段只给下界_上界推出来_互不重叠_覆盖全部_首末段开口() {
        List<BandScheme.Band> bands = DimensionRules.bands(BandScheme.Kind.CUT,
                List.of(cut("Φ12–14", null), cut("Φ16–25", "16"), cut("Φ28–40", "28")));

        assertThat(bands).extracting(BandScheme.Band::seq).containsExactly(1, 2, 3);
        assertThat(bands.get(0).lower()).isNull();
        assertThat(bands.get(0).upper()).isEqualByComparingTo("16");
        assertThat(bands.get(1).lower()).isEqualByComparingTo("16");
        assertThat(bands.get(1).upper()).isEqualByComparingTo("28");
        assertThat(bands.get(2).lower()).isEqualByComparingTo("28");
        assertThat(bands.get(2).upper()).isNull();

        // 显示的顺序可以从高到低（公斤段）：上界照样是比它大的最小的那个下界
        List<BandScheme.Band> ratio = DimensionRules.bands(BandScheme.Kind.RATIO, List.of(cut("理重 97% 以上", "0.97"),
                cut("理重 95%–97%", "0.95"), cut("理重 92%–95%", "0.92"), cut("理重 92% 以下", null)));
        assertThat(ratio.get(0).upper()).isNull();
        assertThat(ratio.get(1).upper()).isEqualByComparingTo("0.97");
        assertThat(ratio.get(2).upper()).isEqualByComparingTo("0.95");
        assertThat(ratio.get(3).lower()).isNull();
        assertThat(ratio.get(3).upper()).isEqualByComparingTo("0.92");
    }

    @Test
    void 数值段不合规则的都报分段不符合规则() {
        // 两个开口的首段：会重叠
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.CUT, List.of(cut("甲", null), cut("乙", null),
                cut("丙", "10"))), DimensionErrorCode.BAND_INVALID);
        // 没有开口的首段：分段点以下的没有覆盖到
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.CUT, List.of(cut("甲", "5"), cut("乙", "10"))),
                DimensionErrorCode.BAND_INVALID);
        // 分段点重复：两段重叠
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.CUT, List.of(cut("甲", null), cut("乙", "10"),
                cut("丙", "10.0"))), DimensionErrorCode.BAND_INVALID);
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.CUT, List.of(cut("甲", null), cut("乙", "-1"))),
                DimensionErrorCode.BAND_INVALID);
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.CUT, List.of(cut("甲", null), cut("乙", "1.23456"))),
                DimensionErrorCode.BAND_INVALID);
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.RATIO, List.of(cut("甲", null), cut("乙", "0"))),
                DimensionErrorCode.BAND_INVALID);
        assertThatCode(() -> DimensionRules.bands(BandScheme.Kind.CUT, List.of(cut("甲", null), cut("乙", "0"))))
                .doesNotThrowAnyException();
        // 数值段不能带规格成员
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.CUT, List.of(cut("甲", null),
                new BandDraft("乙", new BigDecimal("10"), List.of("Φ12")))), DimensionErrorCode.BAND_INVALID);
    }

    @Test
    void 段数二到五十_名称不能为空不能重复_要说明怎么分段() {
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.CUT, List.of(cut("甲", null))),
                DimensionErrorCode.BAND_INVALID);
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.CUT, List.of()), DimensionErrorCode.BAND_INVALID);
        List<BandDraft> many = new ArrayList<>();
        many.add(cut("段0", null));
        for (int i = 1; i <= DimensionRules.MAX_BANDS; i++) {
            many.add(cut("段" + i, Integer.toString(i)));
        }
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.CUT, many), DimensionErrorCode.BAND_INVALID);
        assertThatCode(() -> DimensionRules.bands(BandScheme.Kind.CUT, many.subList(0, DimensionRules.MAX_BANDS)))
                .doesNotThrowAnyException();

        assertCode(() -> DimensionRules.bands(BandScheme.Kind.CUT, List.of(cut(" ", null), cut("乙", "10"))),
                DimensionErrorCode.BAND_INVALID);
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.CUT, List.of(cut(null, null), cut("乙", "10"))),
                DimensionErrorCode.BAND_INVALID);
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.CUT, List.of(cut("甲", null), cut(" 甲 ", "10"))),
                DimensionErrorCode.BAND_INVALID);
        assertCode(() -> DimensionRules.bands(null, List.of(cut("甲", null), cut("乙", "10"))),
                DimensionErrorCode.BAND_INVALID);
    }

    @Test
    void 按规格归组的段_每段要有规格_一个规格只属于一段_不能带分段点() {
        List<BandScheme.Band> bands = DimensionRules.bands(BandScheme.Kind.GROUP,
                List.of(group("HW 系列", "HW100×100", " HW200×200 "), group("HN 系列", "HN300×150")));
        assertThat(bands.get(0).members()).containsExactly("HW100×100", "HW200×200");
        assertThat(bands.get(0).lower()).isNull();
        assertThat(bands.get(0).upper()).isNull();
        assertThat(bands.get(1).seq()).isEqualTo(2);

        assertCode(() -> DimensionRules.bands(BandScheme.Kind.GROUP, List.of(group("甲", "Φ12"), group("乙"))),
                DimensionErrorCode.BAND_INVALID);
        // 写法不一样、其实是同一个规格的，出现在两段里也不行
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.GROUP, List.of(group("甲", "Φ12"), group("乙", "φ12"))),
                DimensionErrorCode.BAND_INVALID);
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.GROUP, List.of(group("甲", "Φ12", "Φ12"),
                group("乙", "Φ14"))), DimensionErrorCode.BAND_INVALID);
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.GROUP, List.of(group("甲", "Φ12"),
                new BandDraft("乙", new BigDecimal("10"), List.of("Φ14")))), DimensionErrorCode.BAND_INVALID);
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.GROUP, List.of(group("甲", "Φ12"), group("乙", " "))),
                DimensionErrorCode.BAND_INVALID);
        String[] tooMany = new String[DimensionRules.MAX_BAND_MEMBERS];
        for (int i = 0; i < tooMany.length; i++) {
            tooMany[i] = "规格" + i;
        }
        assertCode(() -> DimensionRules.bands(BandScheme.Kind.GROUP, List.of(group("甲", tooMany), group("乙", "多的"))),
                DimensionErrorCode.BAND_INVALID);
    }

    @Test
    void 两套分段一样不一样_不看标识_看方式名称界限和成员() {
        BandScheme current = new BandScheme(1, 700101, 71011, BandScheme.Kind.CUT, 1, LocalDate.of(2026, 1, 1), true,
                List.of(new BandScheme.Band(11, 1, "甲", null, new BigDecimal("16.0000"), List.of()),
                        new BandScheme.Band(12, 2, "乙", new BigDecimal("16.0000"), null, List.of())));

        assertThat(DimensionRules.sameBands(current, BandScheme.Kind.CUT,
                DimensionRules.bands(BandScheme.Kind.CUT, List.of(cut("甲", null), cut("乙", "16"))))).isTrue();
        assertThat(DimensionRules.sameBands(current, BandScheme.Kind.CUT,
                DimensionRules.bands(BandScheme.Kind.CUT, List.of(cut("甲", null), cut("乙", "18"))))).isFalse();
        assertThat(DimensionRules.sameBands(current, BandScheme.Kind.CUT,
                DimensionRules.bands(BandScheme.Kind.CUT, List.of(cut("甲", null), cut("丙", "16"))))).isFalse();
        assertThat(DimensionRules.sameBands(current, BandScheme.Kind.CUT, DimensionRules.bands(BandScheme.Kind.CUT,
                List.of(cut("甲", null), cut("乙", "16"), cut("丙", "28"))))).isFalse();
        assertThat(DimensionRules.sameBands(current, BandScheme.Kind.RATIO,
                DimensionRules.bands(BandScheme.Kind.RATIO, List.of(cut("甲", null), cut("乙", "16"))))).isFalse();

        BandScheme grouped = new BandScheme(2, 700601, 71041, BandScheme.Kind.GROUP, 1, LocalDate.of(2026, 1, 1),
                true, List.of(new BandScheme.Band(21, 1, "甲", null, null, List.of("HW100×100")),
                        new BandScheme.Band(22, 2, "乙", null, null, List.of("HN300×150"))));
        assertThat(DimensionRules.sameBands(grouped, BandScheme.Kind.GROUP, DimensionRules.bands(BandScheme.Kind.GROUP,
                List.of(group("甲", "hw100x100"), group("乙", "HN300×150"))))).isTrue();
        assertThat(DimensionRules.sameBands(grouped, BandScheme.Kind.GROUP, DimensionRules.bands(BandScheme.Kind.GROUP,
                List.of(group("甲", "HW100×100", "HW150×150"), group("乙", "HN300×150"))))).isFalse();
    }

    // ---------------------------------------------------------------- 理论重量（MD-21）

    @Test
    void 理论重量是正数不超过三位小数_型号不能为空_标准可以不填() {
        assertThat(DimensionRules.kgPerMeter(new BigDecimal("27.929"))).isEqualByComparingTo("27.929");
        for (String bad : new String[] {"0", "-1", "27.9291", "100000"}) {
            assertCode(() -> DimensionRules.kgPerMeter(new BigDecimal(bad)), DimensionErrorCode.CHANGE_INVALID);
        }
        assertCode(() -> DimensionRules.kgPerMeter(null), DimensionErrorCode.CHANGE_INVALID);

        assertThat(DimensionRules.modelCode(" 20a ")).isEqualTo("20a");
        for (String bad : new String[] {null, "", " ", "型".repeat(65)}) {
            assertCode(() -> DimensionRules.modelCode(bad), DimensionErrorCode.CHANGE_INVALID);
        }

        assertThat(DimensionRules.standard(null)).isNull();
        assertThat(DimensionRules.standard("  ")).isNull();
        assertThat(DimensionRules.standard(" GB/T 706 ")).isEqualTo("GB/T 706");
        assertCode(() -> DimensionRules.standard("标".repeat(33)), DimensionErrorCode.CHANGE_INVALID);
    }
}
