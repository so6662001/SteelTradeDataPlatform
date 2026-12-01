package com.sdp.disclosure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * 展示时的取整（PV-25）：取到单位的整数倍，正好在中间的四舍五入。
 */
class RoundingRuleTest {

    @ParameterizedTest(name = "取整到 {0}：{1} → {2}")
    @CsvSource({
            // 取整到 1 吨
            "1,0,0",
            "1,0.499,0",
            "1,0.5,1",
            "1,0.501,1",
            "1,1.499,1",
            "1,1.5,2",
            "1,2.5,3",
            "1,1234.4999,1234",
            "1,1234.5,1235",
            // 取整到 10 吨
            "10,4.999,0",
            "10,5,10",
            "10,14.999,10",
            "10,15,20",
            "10,25,30",
            "10,1234.5,1230",
            "10,1235,1240",
            // 取整到 100 吨
            "100,49.999,0",
            "100,50,100",
            "100,149.999,100",
            "100,150,200",
            "100,1250,1300",
            // 数量按品名配置的精度
            "0.1,0.04,0.0",
            "0.1,0.05,0.1",
            "0.1,12.349,12.3",
            "0.1,12.35,12.4",
            "0.01,3.14159,3.14",
            "0.01,3.145,3.15",
            // 负数：中间值往绝对值大的一边取。内核不会展示负数（合计不是正数的格子屏蔽），规则本身对负数也要有定义
            "1,-0.499,0",
            "1,-0.5,-1",
            "10,-15,-20"})
    void roundsHalfUp(String step, String value, String expected) {
        assertThat(RoundingRule.ofStep(step).round(new BigDecimal(value))).isEqualByComparingTo(expected);
    }

    @Test
    void roundedValueIsWrittenWithoutExponent() {
        // 取整到 10、100 吨的结果写出来是 1230、1300，不是 1.23E+3
        assertThat(RoundingRule.ofStep("10").round(new BigDecimal("1234.5")).toString()).isEqualTo("1230");
        assertThat(RoundingRule.ofStep("100").round(new BigDecimal("1250")).toString()).isEqualTo("1300");
        assertThat(RoundingRule.ofStep("1").round(new BigDecimal("1234.5")).toString()).isEqualTo("1235");
        assertThat(RoundingRule.ofStep("0.1").round(new BigDecimal("12.35")).toString()).isEqualTo("12.4");
    }

    @Test
    void agreesWithIntegerArithmeticOnEveryValue() {
        // 0 到 2,500.000 之间每一个千分位的数，三种吨位修约和一种数量精度，逐个和整数运算的参考结果比。
        // 参考实现：全部换成千分位的整数，余数的两倍不小于单位就进一。
        long[] stepsInThousandths = {1_000, 10_000, 100_000, 100};
        String[] steps = {"1", "10", "100", "0.1"};
        long checked = 0;
        for (int s = 0; s < steps.length; s++) {
            RoundingRule rule = RoundingRule.ofStep(steps[s]);
            long step = stepsInThousandths[s];
            for (long thousandths = 0; thousandths <= 2_500_000; thousandths++) {
                long quotient = thousandths / step;
                long remainder = thousandths % step;
                long expected = (remainder * 2 >= step ? quotient + 1 : quotient) * step;
                BigDecimal actual = rule.round(BigDecimal.valueOf(thousandths, 3));
                if (actual.compareTo(BigDecimal.valueOf(expected, 3)) != 0) {
                    fail("取整到 " + steps[s] + "：" + BigDecimal.valueOf(thousandths, 3) + " 应当是 "
                            + BigDecimal.valueOf(expected, 3) + "，实际 " + actual);
                }
                checked++;
            }
        }
        assertThat(checked).isEqualTo(4L * 2_500_001L);
    }

    @Test
    void roundedValueIsAlwaysAMultipleOfTheStepAndWithinHalfAStep() {
        RoundingRule rule = RoundingRule.ofStep("10");
        BigDecimal half = new BigDecimal("5");
        for (long thousandths = 0; thousandths <= 200_000; thousandths += 7) {
            BigDecimal value = BigDecimal.valueOf(thousandths, 3);
            BigDecimal rounded = rule.round(value);
            assertThat(rounded.remainder(BigDecimal.TEN).signum()).isZero();
            assertThat(rounded.subtract(value).abs()).isLessThanOrEqualTo(half);
        }
    }

    @Test
    void stepMustBePositive() {
        assertThatThrownBy(() -> RoundingRule.ofStep("0")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RoundingRule.ofStep("-1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RoundingRule(BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void stepMustBeANumber() {
        assertThatThrownBy(() -> RoundingRule.ofStep("十")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RoundingRule.ofStep("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RoundingRule.ofStep(null)).isInstanceOf(NullPointerException.class);
    }
}
