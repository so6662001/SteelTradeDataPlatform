package com.sdp.masterdata.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 规格写法的统一，和分段字典里“一个数、一个规格落在哪一段”。
 */
class SpecKeysTest {

    @Test
    void 乘号_直径符号_大小写_空白都统一() {
        assertThat(SpecKeys.text("  100×50x2.75 ")).isEqualTo("100*50*2.75");
        assertThat(SpecKeys.text(null)).isEmpty();
        for (String same : new String[] {"50*100", "50×100", "50x100", "50X100", "50＊100", " 50 * 100 "}) {
            assertThat(SpecKeys.key(same)).as(same).isEqualTo("50*100");
        }
        for (String same : new String[] {"Φ108", "φ108", "Ф108", "ф108", " φ 108"}) {
            assertThat(SpecKeys.key(same)).as(same).isEqualTo("Φ108");
        }
        assertThat(SpecKeys.key("dn50")).isEqualTo("DN50");
        assertThat(SpecKeys.key("hw200×200")).isEqualTo("HW200*200");
        assertThat(SpecKeys.key("∠50×5")).isEqualTo("∠50*5");
    }

    @Test
    void 写法里的数按先后取出来_位数多得离谱的不认() {
        assertThat(SpecKeys.numbers("50*100*2.75")).containsExactly(new BigDecimal("50"), new BigDecimal("100"),
                new BigDecimal("2.75"));
        assertThat(SpecKeys.numbers("外径21.3")).containsExactly(new BigDecimal("21.3"));
        assertThat(SpecKeys.numbers(null)).isEmpty();
        assertThat(SpecKeys.numbers("C")).isEmpty();
        assertThat(SpecKeys.numbers("1234567890123*5")).containsExactly(new BigDecimal("5"));
        assertThat(SpecKeys.firstNumber("Φ12–14")).isEqualByComparingTo("12");
        assertThat(SpecKeys.firstNumber("直角扣件")).isNull();
    }

    @Test
    void 数的标准写法去掉末尾的零_显示的写法照原型() {
        assertThat(SpecKeys.plain(new BigDecimal("2.0"))).isEqualTo("2");
        assertThat(SpecKeys.plain(new BigDecimal("2.750"))).isEqualTo("2.75");
        assertThat(SpecKeys.plain(new BigDecimal("1250"))).isEqualTo("1250");
        assertThat(SpecKeys.plain(new BigDecimal("0.00"))).isEqualTo("0");
        assertThat(SpecKeys.plain(new BigDecimal("1E+3"))).isEqualTo("1000");

        assertThat(SpecKeys.display(new BigDecimal("2"))).isEqualTo("2.0");
        assertThat(SpecKeys.display(new BigDecimal("2.75"))).isEqualTo("2.75");
        assertThat(SpecKeys.display(new BigDecimal("0.45"))).isEqualTo("0.45");
        assertThat(SpecKeys.display(new BigDecimal("12"))).isEqualTo("12.0");
        assertThat(SpecKeys.display(new BigDecimal("1250"))).isEqualTo("1250");
        assertThat(SpecKeys.display(new BigDecimal("100"))).isEqualTo("100");
    }

    @Test
    void 对照表的匹配写法_外径去掉末尾的零_英寸的几种写法算一种() {
        assertThat(SpecKeys.odKey(new BigDecimal("60.30"))).isEqualTo("OD:60.3");
        assertThat(SpecKeys.odKey(new BigDecimal("60"))).isEqualTo("OD:60");
        assertThat(SpecKeys.inchKey("2寸")).isEqualTo("IN:2寸");
        assertThat(SpecKeys.inchKey("2英寸")).isEqualTo("IN:2寸");
        assertThat(SpecKeys.inchKey("2吋")).isEqualTo("IN:2寸");
        assertThat(SpecKeys.inchKey("1 1/2\"")).isEqualTo("IN:11/2\"");
        assertThat(SpecKeys.inchKey("1 1/2″")).isEqualTo("IN:11/2\"");
        assertThat(SpecKeys.inchKey("1 1/2”")).isEqualTo("IN:11/2\"");
    }

    // ---------------------------------------------------------------- 分段：左闭右开，首末段开口（PV-79）

    private static BandScheme scheme(BandScheme.Kind kind, BandScheme.Band... bands) {
        return new BandScheme(1, 700101, 71011, kind, 1, LocalDate.of(2026, 1, 1), true, List.of(bands));
    }

    private static BandScheme.Band cut(int seq, String name, String lower, String upper) {
        return new BandScheme.Band(seq, seq, name, lower == null ? null : new BigDecimal(lower),
                upper == null ? null : new BigDecimal(upper), List.of());
    }

    @Test
    void 数值段左闭右开_首段和末段开口_任何一个数恰好落在一段里() {
        BandScheme scheme = scheme(BandScheme.Kind.CUT, cut(1, "16 以下", null, "16"), cut(2, "16–28", "16", "28"),
                cut(3, "28 以上", "28", null));

        assertThat(scheme.bandOf(new BigDecimal("0")).orElseThrow().name()).isEqualTo("16 以下");
        assertThat(scheme.bandOf(new BigDecimal("15.999")).orElseThrow().name()).isEqualTo("16 以下");
        assertThat(scheme.bandOf(new BigDecimal("16")).orElseThrow().name()).isEqualTo("16–28");
        assertThat(scheme.bandOf(new BigDecimal("27.99")).orElseThrow().name()).isEqualTo("16–28");
        assertThat(scheme.bandOf(new BigDecimal("28")).orElseThrow().name()).isEqualTo("28 以上");
        assertThat(scheme.bandOf(new BigDecimal("99999")).orElseThrow().name()).isEqualTo("28 以上");
        assertThat(scheme.bandOf(null)).isEmpty();
        for (String value : new String[] {"0.01", "12", "16", "20", "28", "40", "1000"}) {
            assertThat(scheme.bands().stream().filter(b -> b.contains(new BigDecimal(value))).count())
                    .as(value + " 落在几段里").isEqualTo(1);
        }
    }

    @Test
    void 规格落在哪一段_分段点的取第一个数_归组的看成员_比值分段不能这样问() {
        BandScheme cut = scheme(BandScheme.Kind.CUT, cut(1, "Φ12–14", null, "16"), cut(2, "Φ16–25", "16", "28"),
                cut(3, "Φ28–40", "28", null));
        assertThat(cut.bandOfSpec("Φ14").orElseThrow().name()).isEqualTo("Φ12–14");
        assertThat(cut.bandOfSpec("φ25").orElseThrow().name()).isEqualTo("Φ16–25");
        assertThat(cut.bandOfSpec("32").orElseThrow().name()).isEqualTo("Φ28–40");
        assertThat(cut.bandOfSpec("盘圆")).isEmpty();
        assertThat(cut.bandOfSpec(null)).isEmpty();

        BandScheme group = scheme(BandScheme.Kind.GROUP,
                new BandScheme.Band(1, 1, "HW 系列", null, null, List.of("HW100×100", "HW200×200")),
                new BandScheme.Band(2, 2, "HN 系列", null, null, List.of("HN300×150")));
        assertThat(group.bandOfSpec("hw200x200").orElseThrow().name()).isEqualTo("HW 系列");
        assertThat(group.bandOfSpec("HN300×150").orElseThrow().name()).isEqualTo("HN 系列");
        assertThat(group.bandOfSpec("HM148×100")).isEmpty();
        assertThat(group.bandOf(new BigDecimal("200"))).isEmpty();

        BandScheme ratio = scheme(BandScheme.Kind.RATIO, cut(1, "理重 97% 以上", "0.97", null),
                cut(2, "理重 97% 以下", null, "0.97"));
        assertThat(ratio.bandOfSpec("20a")).isEmpty();
        assertThat(ratio.bandOf(new BigDecimal("0.97")).orElseThrow().name()).isEqualTo("理重 97% 以上");
        assertThat(ratio.bandOf(new BigDecimal("0.9699")).orElseThrow().name()).isEqualTo("理重 97% 以下");
    }
}
