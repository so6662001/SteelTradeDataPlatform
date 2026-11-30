package com.sdp.masterdata.material;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.error.ErrorCode;
import java.util.ArrayList;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/**
 * 写法的归一和材质牌号的规则，一条规则一组用例；每个不允许的写法都要报对应的错误码。
 */
class MaterialRulesTest {

    private static void assertCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    // ---------------------------------------------------------------- 归一

    @Test
    void 归一_全角转半角_去掉空白_转小写_标点不动() {
        assertThat(MatchText.normalize("HRB400E")).isEqualTo("hrb400e");
        assertThat(MatchText.normalize("ＨＲＢ４００Ｅ")).isEqualTo("hrb400e");
        assertThat(MatchText.normalize(" HRB 400\tE\u3000")).isEqualTo("hrb400e");
        assertThat(MatchText.normalize("20 号钢")).isEqualTo("20号钢");
        assertThat(MatchText.normalize("Ⅲ级抗震")).isEqualTo("iii级抗震");
        // 加号、井号、横线、斜线是牌号之间的区别，不能丢
        assertThat(MatchText.normalize("DX51D+Z")).isEqualTo("dx51d+z").isNotEqualTo(MatchText.normalize("DX51DZ"));
        assertThat(MatchText.normalize("20#")).isEqualTo("20#").isNotEqualTo(MatchText.normalize("20"));
        assertThat(MatchText.normalize("HG-LOCK")).isNotEqualTo(MatchText.normalize("HGLOCK"));
        assertThat(MatchText.normalize("/")).isEqualTo("/");
        assertThat(MatchText.normalize(null)).isEmpty();
        assertThat(MatchText.normalize(" \u00a0\u3000")).isEmpty();
    }

    @Test
    void 整理_去掉首尾空白_中间连续的空白收成一个空格() {
        assertThat(MatchText.clean("  A615   Gr.60 ")).isEqualTo("A615 Gr.60");
        assertThat(MatchText.clean("HG\u3000锁扣\t")).isEqualTo("HG 锁扣");
        assertThat(MatchText.clean(null)).isEmpty();
        assertThat(MatchText.clean("   ")).isEmpty();
    }

    // ---------------------------------------------------------------- 牌号和文字

    @Test
    void 标准牌号_不能为空_不超过64个字符_不带控制字符() {
        assertThat(MaterialRules.gradeCode(" Q355B ")).isEqualTo("Q355B");
        assertThat(MaterialRules.gradeCode("A".repeat(64))).hasSize(64);

        assertCode(() -> MaterialRules.gradeCode(null), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MaterialRules.gradeCode("  "), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MaterialRules.gradeCode("A".repeat(65)), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MaterialRules.gradeCode("Q355\u0000B"), MaterialErrorCode.CHANGE_INVALID);
    }

    @Test
    void 给人看的文字_空的当没有_太长的拒绝() {
        assertThat(MaterialRules.optionalText("钢种", null, 64)).isNull();
        assertThat(MaterialRules.optionalText("钢种", "  ", 64)).isNull();
        assertThat(MaterialRules.optionalText("钢种", " 碳素  结构钢 ", 64)).isEqualTo("碳素 结构钢");

        assertCode(() -> MaterialRules.optionalText("钢种", "钢".repeat(65), 64), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MaterialRules.optionalText("钢种", "钢\u0007", 64), MaterialErrorCode.CHANGE_INVALID);
    }

    // ---------------------------------------------------------------- 别名

    @Test
    void 别名_逐个整理_顺序不变() {
        assertThat(MaterialRules.aliases("Q235B", List.of(" Q235 ", "普碳", "A3")))
                .containsExactly("Q235", "普碳", "A3");
        assertThat(MaterialRules.aliases("Q235B", List.of())).isEmpty();
    }

    @Test
    void 别名_不能是空的_不能太长() {
        assertCode(() -> MaterialRules.aliases("Q235B", List.of("Q235", " ")), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MaterialRules.aliases("Q235B", List.of("A".repeat(65))), MaterialErrorCode.CHANGE_INVALID);
        List<String> withNull = new ArrayList<>();
        withNull.add(null);
        assertCode(() -> MaterialRules.aliases("Q235B", withNull), MaterialErrorCode.CHANGE_INVALID);
    }

    @Test
    void 别名_归一以后不能和标准名相同_互相也不能相同() {
        assertCode(() -> MaterialRules.aliases("Q235B", List.of("q235b")), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MaterialRules.aliases("Q235B", List.of("Ｑ２３５Ｂ")), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MaterialRules.aliases("Q235B", List.of("Q 235 B")), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MaterialRules.aliases("Q235B", List.of("A3", "a3")), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MaterialRules.aliases("Q235B", List.of("普 碳", "普碳")), MaterialErrorCode.CHANGE_INVALID);
    }

    @Test
    void 别名_最多200个() {
        List<String> many = new ArrayList<>();
        for (int i = 0; i < MaterialRules.MAX_ALIASES; i++) {
            many.add("别名" + i);
        }
        assertThat(MaterialRules.aliases("Q235B", many)).hasSize(MaterialRules.MAX_ALIASES);

        many.add("再多一个");
        assertCode(() -> MaterialRules.aliases("Q235B", many), MaterialErrorCode.CHANGE_INVALID);
    }

    @Test
    void 变更依据_单号_提交人_原因都要有() {
        assertThat(new MaterialChangeContext("MC-1", 1, "张三", "新国标", null).impact()).isNull();

        assertThatThrownBy(() -> new MaterialChangeContext(" ", 1, "张三", "新国标", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MaterialChangeContext("MC-1", 1, null, "新国标", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MaterialChangeContext("MC-1", 1, "张三", "", null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
