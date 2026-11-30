package com.sdp.enterprise.listing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.enterprise.listing.DeclarationCheckRules.Finding;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 申报核对的判断（DQ-28）：连续几个月上传了没有申报的大类，或者申报的大类一直没有数据。 */
class DeclarationCheckRulesTest {

    private static final String STEEL = "CONSTRUCTION_STEEL";
    private static final String PLATE = "MEDIUM_PLATE";
    private static final String PIPE = "PIPE";
    private static final String AUX = "AUX_MATERIAL";

    private static final YearMonth AUG = YearMonth.of(2026, 8);
    private static final YearMonth SEP = YearMonth.of(2026, 9);
    private static final YearMonth OCT = YearMonth.of(2026, 10);

    @Test
    void 申报和上传对得上_没有不符() {
        Finding finding = DeclarationCheckRules.evaluate(List.of(STEEL, PLATE),
                List.of(month(AUG, STEEL, 70, PLATE, 30), month(SEP, STEEL, 65, PLATE, 35),
                        month(OCT, STEEL, 72, PLATE, 28)), 3, 10);

        assertThat(finding.evaluated()).isTrue();
        assertThat(finding.mismatched()).isFalse();
        assertThat(finding.months()).isEqualTo(3);
        assertThat(finding.noDataCodes()).isEmpty();
        assertThat(finding.undeclaredCodes()).isEmpty();
    }

    @Test
    void 连续三个月上传了没有申报的大类_占比每个月都到了阈值() {
        Finding finding = DeclarationCheckRules.evaluate(List.of(STEEL),
                List.of(month(AUG, STEEL, 80, PIPE, 20), month(SEP, STEEL, 85, PIPE, 15),
                        month(OCT, STEEL, 90, PIPE, 10)), 3, 10);

        assertThat(finding.mismatched()).isTrue();
        assertThat(finding.undeclaredCodes()).containsExactly(PIPE);
        assertThat(finding.noDataCodes()).isEmpty();
    }

    @Test
    void 没有申报的大类有一个月占比不到阈值_不算() {
        Finding finding = DeclarationCheckRules.evaluate(List.of(STEEL),
                List.of(month(AUG, STEEL, 80, PIPE, 20), month(SEP, STEEL, 91, PIPE, 9),
                        month(OCT, STEEL, 80, PIPE, 20)), 3, 10);

        assertThat(finding.evaluated()).isTrue();
        assertThat(finding.mismatched()).isFalse();
    }

    @Test
    void 没有申报的大类有一个月没有数据_不算() {
        Finding finding = DeclarationCheckRules.evaluate(List.of(STEEL),
                List.of(month(AUG, STEEL, 80, PIPE, 20), month(SEP, STEEL, 100), month(OCT, STEEL, 80, PIPE, 20)),
                3, 10);

        assertThat(finding.mismatched()).isFalse();
    }

    @Test
    void 申报的大类连续三个月没有任何数据() {
        Finding finding = DeclarationCheckRules.evaluate(List.of(STEEL, AUX),
                List.of(month(AUG, STEEL, 100), month(SEP, STEEL, 100), month(OCT, STEEL, 100)), 3, 10);

        assertThat(finding.mismatched()).isTrue();
        assertThat(finding.noDataCodes()).containsExactly(AUX);
        assertThat(finding.undeclaredCodes()).isEmpty();
    }

    @Test
    void 申报的大类只要有一个月有数据_哪怕很少_就不算没有数据() {
        Finding finding = DeclarationCheckRules.evaluate(List.of(STEEL, AUX),
                List.of(month(AUG, STEEL, 100), month(SEP, STEEL, 99.9, AUX, 0.1), month(OCT, STEEL, 100)), 3, 10);

        assertThat(finding.mismatched()).isFalse();
    }

    @Test
    void 给了占比是零的一行_和没有数据一样() {
        Finding finding = DeclarationCheckRules.evaluate(List.of(STEEL, AUX),
                List.of(month(AUG, STEEL, 100, AUX, 0), month(SEP, STEEL, 100, AUX, 0),
                        month(OCT, STEEL, 100, AUX, 0)), 3, 10);

        assertThat(finding.noDataCodes()).containsExactly(AUX);
    }

    @Test
    void 两种不符可以同时有() {
        Finding finding = DeclarationCheckRules.evaluate(List.of(STEEL, AUX),
                List.of(month(AUG, STEEL, 60, PIPE, 25, PLATE, 15), month(SEP, STEEL, 60, PIPE, 25, PLATE, 15),
                        month(OCT, STEEL, 60, PIPE, 25, PLATE, 15)), 3, 10);

        assertThat(finding.noDataCodes()).containsExactly(AUX);
        assertThat(finding.undeclaredCodes()).as("按编码排").containsExactly(PLATE, PIPE);
    }

    @Test
    void 只看最新那个月往前数的连续几个月_更早的月份不看() {
        // 六月、七月有管材，最近三个月没有：对得上
        List<MonthlyShares> months = List.of(month(YearMonth.of(2026, 6), STEEL, 50, PIPE, 50),
                month(YearMonth.of(2026, 7), STEEL, 50, PIPE, 50), month(AUG, STEEL, 100), month(SEP, STEEL, 100),
                month(OCT, STEEL, 100));

        assertThat(DeclarationCheckRules.evaluate(List.of(STEEL), months, 3, 10).mismatched()).isFalse();
    }

    @Test
    void 月份的顺序不限() {
        Finding finding = DeclarationCheckRules.evaluate(List.of(STEEL),
                List.of(month(OCT, STEEL, 80, PIPE, 20), month(AUG, STEEL, 80, PIPE, 20),
                        month(SEP, STEEL, 80, PIPE, 20)), 3, 10);

        assertThat(finding.undeclaredCodes()).containsExactly(PIPE);
    }

    @Test
    void 月份不够_不下结论() {
        Finding finding = DeclarationCheckRules.evaluate(List.of(STEEL),
                List.of(month(SEP, STEEL, 80, PIPE, 20), month(OCT, STEEL, 80, PIPE, 20)), 3, 10);

        assertThat(finding.evaluated()).isFalse();
        assertThat(finding.mismatched()).isFalse();
        assertThat(finding.distribution()).isEmpty();
    }

    @Test
    void 中间缺了一个月_不连续_不下结论() {
        Finding finding = DeclarationCheckRules.evaluate(List.of(STEEL),
                List.of(month(YearMonth.of(2026, 7), STEEL, 80, PIPE, 20), month(AUG, STEEL, 80, PIPE, 20),
                        month(OCT, STEEL, 80, PIPE, 20)), 3, 10);

        assertThat(finding.evaluated()).isFalse();
    }

    @Test
    void 有一个月整个月没有上传数据_不下结论_那是报送的问题不是申报的问题() {
        Finding finding = DeclarationCheckRules.evaluate(List.of(STEEL, AUX),
                List.of(month(AUG, STEEL, 100), new MonthlyShares(SEP, List.of()), month(OCT, STEEL, 100)), 3, 10);

        assertThat(finding.evaluated()).isFalse();
    }

    @Test
    void 企业没有申报任何大类_或者一个月的分布都没有给_不下结论() {
        assertThat(DeclarationCheckRules.evaluate(List.of(), List.of(month(OCT, STEEL, 100)), 1, 10).evaluated())
                .isFalse();
        assertThat(DeclarationCheckRules.evaluate(List.of(STEEL), List.of(), 1, 10).evaluated()).isFalse();
    }

    @Test
    void 跨年的连续月份也认() {
        Finding finding = DeclarationCheckRules.evaluate(List.of(STEEL),
                List.of(month(YearMonth.of(2026, 11), STEEL, 80, PIPE, 20),
                        month(YearMonth.of(2026, 12), STEEL, 80, PIPE, 20),
                        month(YearMonth.of(2027, 1), STEEL, 80, PIPE, 20)), 3, 10);

        assertThat(finding.undeclaredCodes()).containsExactly(PIPE);
    }

    @Test
    void 阈值是参数_连续月数和占比都可以改() {
        List<MonthlyShares> months = List.of(month(AUG, STEEL, 100), month(SEP, STEEL, 70, PIPE, 30),
                month(OCT, STEEL, 75, PIPE, 25));

        // 连续 3 个月：八月没有管材，不算
        assertThat(DeclarationCheckRules.evaluate(List.of(STEEL), months, 3, 10).mismatched()).isFalse();
        // 连续 2 个月：算
        Finding two = DeclarationCheckRules.evaluate(List.of(STEEL), months, 2, 10);
        assertThat(two.undeclaredCodes()).containsExactly(PIPE);
        assertThat(two.months()).isEqualTo(2);
        // 连续 2 个月、占比 30%：十月只有 25%，不算
        assertThat(DeclarationCheckRules.evaluate(List.of(STEEL), months, 2, 30).mismatched()).isFalse();
        // 占比正好等于阈值算达到
        assertThat(DeclarationCheckRules.evaluate(List.of(STEEL), months, 2, 25).undeclaredCodes())
                .containsExactly(PIPE);
    }

    @Test
    void 大类分布是这几个月各月占比的平均_一位小数_高的在前() {
        Finding finding = DeclarationCheckRules.evaluate(List.of(STEEL),
                List.of(month(AUG, STEEL, 80, PIPE, 20), month(SEP, STEEL, 70, PIPE, 20, AUX, 10),
                        month(OCT, STEEL, 75.5, PIPE, 24.5)), 3, 10);

        assertThat(finding.distribution()).containsExactly(share(STEEL, "75.2"), share(PIPE, "21.5"),
                share(AUX, "3.3"));
    }

    @Test
    void 阈值不合理_同一个月给了两次_一个月里一个大类给了两行_都是调用的一方写错了() {
        assertThatThrownBy(() -> DeclarationCheckRules.evaluate(List.of(STEEL), List.of(), 0, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DeclarationCheckRules.evaluate(List.of(STEEL), List.of(), 3, 101))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DeclarationCheckRules.evaluate(List.of(STEEL),
                List.of(month(OCT, STEEL, 100), month(OCT, STEEL, 100)), 1, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> month(OCT, STEEL, 50, STEEL, 50)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CategoryShare(STEEL, new BigDecimal("100.1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CategoryShare("bad code", BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 跟进状态_待跟进和已提醒是还在跟进_另外两种是结束了() {
        assertThat(CheckStatus.FOLLOW_UP.open()).isTrue();
        assertThat(CheckStatus.REMINDED.open()).isTrue();
        assertThat(CheckStatus.CORRECTED.open()).isFalse();
        assertThat(CheckStatus.EXPLAINED.open()).isFalse();
        assertThat(ExplainOutcome.CORRECTED.next(CheckStatus.REMINDED)).isEqualTo(CheckStatus.CORRECTED);
        assertThat(ExplainOutcome.EXPLAINED.next(CheckStatus.FOLLOW_UP)).isEqualTo(CheckStatus.EXPLAINED);
        assertThat(ExplainOutcome.FOLLOW_UP.next(CheckStatus.REMINDED)).isEqualTo(CheckStatus.REMINDED);
        assertThat(ExplainOutcome.FOLLOW_UP.next(CheckStatus.FOLLOW_UP)).isEqualTo(CheckStatus.FOLLOW_UP);
        assertThat(RemindChannel.SITE_MESSAGE.notifies()).isTrue();
        assertThat(RemindChannel.SMS.notifies()).isTrue();
        assertThat(RemindChannel.PHONE.notifies()).as("电话回访只记一笔").isFalse();
    }

    /** 一个月的分布：大类编码和占比交替着给。 */
    static MonthlyShares month(YearMonth month, Object... codeAndPercent) {
        List<CategoryShare> shares = new ArrayList<>();
        for (int i = 0; i < codeAndPercent.length; i += 2) {
            shares.add(new CategoryShare((String) codeAndPercent[i],
                    new BigDecimal(codeAndPercent[i + 1].toString())));
        }
        return new MonthlyShares(month, shares);
    }

    private static CategoryShare share(String code, String percent) {
        return new CategoryShare(code, new BigDecimal(percent));
    }
}
