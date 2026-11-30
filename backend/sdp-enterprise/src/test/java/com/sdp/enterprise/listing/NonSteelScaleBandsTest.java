package com.sdp.enterprise.listing;

import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.auth.Feature;
import com.sdp.common.params.ParamErrorCode;
import com.sdp.common.params.SingleObjectChangeType;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 规模档（非钢材）的分界值（DN-130）：默认值、解析、各档的写法、调整以后怎么归档，以及它作为规则型变更的登记。 */
class NonSteelScaleBandsTest {

    @Test
    void 默认值是原型的示例_五百万_两千万_一亿_共四档() {
        assertThat(NonSteelScaleBands.DEFAULT.boundaries()).containsExactly(500, 2000, 10_000);
        assertThat(NonSteelScaleBands.DEFAULT.bands().stream().map(NonSteelBand::label).toList())
                .containsExactly("500 万元以下", "500–2000 万元", "2000 万–1 亿元", "1 亿元以上");
        assertThat(CurrentScaleBands.DEFAULT.versionNo()).isZero();
        assertThat(CurrentScaleBands.DEFAULT.effectiveFrom()).isNull();
    }

    @Test
    void 解析_JSON数组和逗号分开都行_中文逗号和空格也行() {
        assertThat(NonSteelScaleBands.parse("[500,2000,10000]").boundaries()).containsExactly(500, 2000, 10_000);
        assertThat(NonSteelScaleBands.parse(" 300 , 1000 ").boundaries()).containsExactly(300, 1000);
        assertThat(NonSteelScaleBands.parse("300，1000").boundaries()).containsExactly(300, 1000);
        assertThat(NonSteelScaleBands.parse("800").boundaries()).containsExactly(800);
    }

    @Test
    void 解析_不是整数_不是从小到大_有重复_太多_太大_都报取值不合要求() {
        for (String raw : new String[] {null, "", "abc", "500,,2000", "500;2000", "2000,500", "500,500", "0,500",
                "-1,500", "1,2,3,4,5,6,7,8,9,10", "500,99999999", "5.5"}) {
            assertError(() -> NonSteelScaleBands.parse(raw), ParamErrorCode.VALUE_INVALID);
        }
    }

    @Test
    void 存进库里的写法和表里那一列的写法能读回来() {
        NonSteelScaleBands bands = new NonSteelScaleBands(List.of(300, 1000, 5000, 20_000));

        assertThat(bands.canonical()).isEqualTo("[300,1000,5000,20000]");
        assertThat(bands.joined()).isEqualTo("300,1000,5000,20000");
        assertThat(NonSteelScaleBands.parse(bands.canonical())).isEqualTo(bands);
        assertThat(NonSteelScaleBands.parse(bands.joined())).isEqualTo(bands);
        assertThat(bands.describe()).isEqualTo("分界值（万元）：300、1000、5000、20000");
    }

    @Test
    void 各档从低到高_首尾相接_最后一档没有上界() {
        List<NonSteelBand> bands = new NonSteelScaleBands(List.of(300, 1000)).bands();

        assertThat(bands).containsExactly(new NonSteelBand(0, 300), new NonSteelBand(300, 1000),
                new NonSteelBand(1000, null));
    }

    @Test
    void 各档的写法_跨了万和亿的两边都带单位() {
        assertThat(new NonSteelBand(0, 500).label()).isEqualTo("500 万元以下");
        assertThat(new NonSteelBand(500, 2000).label()).isEqualTo("500–2000 万元");
        assertThat(new NonSteelBand(2000, 10_000).label()).isEqualTo("2000 万–1 亿元");
        assertThat(new NonSteelBand(10_000, 50_000).label()).isEqualTo("1–5 亿元");
        assertThat(new NonSteelBand(10_000, null).label()).isEqualTo("1 亿元以上");
        assertThat(new NonSteelBand(15_000, null).label()).isEqualTo("15000 万元以上");
    }

    @Test
    void 上下界不对的档建不出来() {
        assertThatThrownBy(() -> new NonSteelBand(-1, 500)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NonSteelBand(500, 500)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NonSteelBand(500, 100)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 现行的一档要上下界一模一样() {
        assertThat(NonSteelScaleBands.DEFAULT.contains(new NonSteelBand(500, 2000))).isTrue();
        assertThat(NonSteelScaleBands.DEFAULT.contains(new NonSteelBand(10_000, null))).isTrue();
        assertThat(NonSteelScaleBands.DEFAULT.contains(new NonSteelBand(500, 10_000))).isFalse();
        assertThat(NonSteelScaleBands.DEFAULT.contains(new NonSteelBand(0, null))).isFalse();
    }

    @Test
    void 调整以后_整个落在新的一档里的归到那一档() {
        // 原来 500/2000/10000，现在改成 2000/10000：原来的“500 万以下”和“500–2000 万”都落在新的“2000 万以下”里
        NonSteelScaleBands next = new NonSteelScaleBands(List.of(2000, 10_000));

        assertThat(next.resolve(new NonSteelBand(0, 500))).contains(new NonSteelBand(0, 2000));
        assertThat(next.resolve(new NonSteelBand(500, 2000))).contains(new NonSteelBand(0, 2000));
        assertThat(next.resolve(new NonSteelBand(2000, 10_000))).contains(new NonSteelBand(2000, 10_000));
        assertThat(next.resolve(new NonSteelBand(10_000, null))).contains(new NonSteelBand(10_000, null));
    }

    @Test
    void 调整以后_跨了新分界值的落不进任何一档_企业须重新选择() {
        // 现在改成 1000/5000：原来的“500–2000 万”跨了 1000，“2000 万–1 亿”跨了 5000
        NonSteelScaleBands next = new NonSteelScaleBands(List.of(1000, 5000));

        assertThat(next.resolve(new NonSteelBand(0, 500))).contains(new NonSteelBand(0, 1000));
        assertThat(next.resolve(new NonSteelBand(500, 2000))).isEmpty();
        assertThat(next.resolve(new NonSteelBand(2000, 10_000))).isEmpty();
        assertThat(next.resolve(new NonSteelBand(10_000, null))).contains(new NonSteelBand(5000, null));
    }

    // ------------------------------------------------------------ 作为规则型变更

    @Test
    void 规则型变更的登记_编码_编号前缀_权限挂在非钢材下游准入与申报核对上() {
        NonSteelScaleBandChangeType type = new NonSteelScaleBandChangeType();

        assertThat(type.code()).isEqualTo("NS_SCALE_BAND");
        assertThat(type.numberPrefix()).isEqualTo("NSB");
        assertThat(type.label()).isEqualTo("规模档（非钢材）分界值");
        assertThat(type.objectKeys()).containsExactly(SingleObjectChangeType.OBJECT_KEY);
        assertThat(type.access(SingleObjectChangeType.OBJECT_KEY).feature()).isEqualTo(Feature.OP_NS_DOWNSTREAM);
    }

    @Test
    void 规则型变更_提交的内容整理成固定的写法_不合要求的拒绝_默认值是原型的示例() {
        NonSteelScaleBandChangeType type = new NonSteelScaleBandChangeType();
        String key = SingleObjectChangeType.OBJECT_KEY;

        assertThat(type.normalize(key, " 300, 1000 ,5000")).isEqualTo("[300,1000,5000]");
        assertThat(type.describe(key, "[300,1000,5000]")).isEqualTo("分界值（万元）：300、1000、5000");
        assertThat(type.defaultValue(key)).contains("[500,2000,10000]");
        assertError(() -> type.normalize(key, "1000,300"), ParamErrorCode.VALUE_INVALID);
        assertError(() -> type.normalize("other", "300"), ParamErrorCode.UNKNOWN_OBJECT);
    }
}
