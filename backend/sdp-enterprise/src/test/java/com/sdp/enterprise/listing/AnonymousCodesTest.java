package com.sdp.enterprise.listing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 匿名编号的写法（PV-73；原型“华东·建材·A0372”），和大区的对照。 */
class AnonymousCodesTest {

    @Test
    void 序号是一个字母加四位数字_不用容易看混的I和O() {
        Random random = new Random(7);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            String suffix = AnonymousCodes.randomSuffix(random);
            assertThat(suffix).matches("[A-HJ-NP-Z][0-9]{4}");
            assertThat(AnonymousCodes.validSuffix(suffix)).isTrue();
            seen.add(suffix);
        }
        assertThat(seen.size()).as("随机取的，两千个里绝大多数不一样").isGreaterThan(1900);
        assertThat(AnonymousCodes.LETTERS).hasSize(24).doesNotContain("I").doesNotContain("O");
    }

    @Test
    void 不合写法的序号认得出来() {
        assertThat(AnonymousCodes.validSuffix("A0372")).isTrue();
        for (String bad : new String[] {null, "", "A037", "A03721", "I0372", "O0372", "a0372", "AB372", "A03x2"}) {
            assertThat(AnonymousCodes.validSuffix(bad)).as(String.valueOf(bad)).isFalse();
        }
    }

    @Test
    void 完整的编号是大区_主营大类简称_序号_企业自己看到的序号打码() {
        assertThat(AnonymousCodes.display("华东", "建材", "A0372")).isEqualTo("华东·建材·A0372");
        assertThat(AnonymousCodes.masked("华东", "建材")).isEqualTo("华东·建材·*****");
    }

    @Test
    void 大类的简称照原型_没有对照的取名称的前两个字() {
        assertThat(AnonymousCodes.abbreviation("CONSTRUCTION_STEEL", "建筑钢材")).isEqualTo("建材");
        assertThat(AnonymousCodes.abbreviation("HOT_ROLLED_COIL", "热轧板卷")).isEqualTo("热卷");
        assertThat(AnonymousCodes.abbreviation("MEDIUM_PLATE", "中厚板")).isEqualTo("中板");
        assertThat(AnonymousCodes.abbreviation("COLD_ROLLED_COATED", "冷轧及涂镀")).isEqualTo("冷镀");
        assertThat(AnonymousCodes.abbreviation("PIPE", "管材")).isEqualTo("管材");
        assertThat(AnonymousCodes.abbreviation("SECTION_STEEL", "型钢")).isEqualTo("型钢");
        assertThat(AnonymousCodes.abbreviation("SPECIAL_STEEL", "优特钢")).isEqualTo("优特");
        assertThat(AnonymousCodes.abbreviation("STAINLESS_STEEL", "不锈钢")).isEqualTo("不锈");
        assertThat(AnonymousCodes.abbreviation("AUX_MATERIAL", "配套辅材")).isEqualTo("辅材");
        assertThat(AnonymousCodes.abbreviation("NS_CEMENT", "水泥")).isEqualTo("水泥");
        assertThat(AnonymousCodes.abbreviation("NS_CABLE", "电线电缆")).isEqualTo("电线");
        assertThat(AnonymousCodes.abbreviation("X1", null)).isEqualTo("X1");
    }

    @Test
    void 大区按行政区划代码的前两位_原型里出现过的省份() {
        assertThat(ListingAreas.areaOf("130200")).as("唐山").isEqualTo("华北");
        assertThat(ListingAreas.areaOf("310100")).as("上海").isEqualTo("华东");
        assertThat(ListingAreas.areaOf("320200")).as("无锡").isEqualTo("华东");
        assertThat(ListingAreas.areaOf("330100")).as("杭州").isEqualTo("华东");
        assertThat(ListingAreas.areaOf("370000")).as("山东").isEqualTo("华东");
        assertThat(ListingAreas.areaOf("440600")).as("佛山").isEqualTo("华南");
        assertThat(ListingAreas.areaOf("510100")).as("成都").isEqualTo("西南");
        assertThat(ListingAreas.areaOf("420100")).as("武汉").isEqualTo("华中");
        assertThat(ListingAreas.areaOf("210100")).as("沈阳").isEqualTo("东北");
        assertThat(ListingAreas.areaOf("610100")).as("西安").isEqualTo("西北");
    }

    @Test
    void 大区_对不上的代码算其他() {
        assertThat(ListingAreas.areaOf(null)).isEqualTo("其他");
        assertThat(ListingAreas.areaOf("")).isEqualTo("其他");
        assertThat(ListingAreas.areaOf("7")).isEqualTo("其他");
        assertThat(ListingAreas.areaOf("710000")).as("港澳台不在七个大区里").isEqualTo("其他");
        assertThat(ListingAreas.areaOf("990000")).isEqualTo("其他");
    }
}
