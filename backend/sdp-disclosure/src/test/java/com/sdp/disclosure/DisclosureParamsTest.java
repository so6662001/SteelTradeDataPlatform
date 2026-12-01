package com.sdp.disclosure;

import static com.sdp.disclosure.Fixtures.CONTRIBUTOR_BANDS;
import static com.sdp.disclosure.Fixtures.prdDefaults;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * 门槛入参的校验，以及第 3、5 步“不少于 N_min”的比较。讲不通的门槛当场报错，不出任何结果。
 */
class DisclosureParamsTest {

    private static DisclosureParams params(int nMin, int k, int d1, int d2, String rounding, List<Integer> bands,
                                           int kPrice, int pd1, int pd2) {
        return new DisclosureParams(nMin, k, d1, d2, rounding, bands, kPrice, pd1, pd2);
    }

    // ------------------------------------------------------------ 第 3、5 步：数据池、品类有效池

    @ParameterizedTest(name = "N_min = 20：{0} 家，够不够 {1}，差 {2} 家")
    @CsvSource({
            "0,false,20",
            "1,false,19",
            "19,false,1",
            "20,true,0",
            "21,true,0",
            "500,true,0"})
    void poolSizeAroundNMin(int enterprises, boolean sufficient, int shortfall) {
        assertThat(DisclosureKernel.judgePool(enterprises, prdDefaults()))
                .isEqualTo(new PoolVerdict(sufficient, shortfall));
    }

    @ParameterizedTest(name = "N_min = {0}：{1} 家不够，{0} 家够")
    @CsvSource({"5,4", "30,29", "200,199"})
    void poolSizeForOtherNMin(int nMin, int below) {
        DisclosureParams p = params(nMin, 5, 50, 80, "1", CONTRIBUTOR_BANDS, 8, 50, 80);
        assertThat(DisclosureKernel.judgePool(below, p)).isEqualTo(new PoolVerdict(false, 1));
        assertThat(DisclosureKernel.judgePool(nMin, p)).isEqualTo(new PoolVerdict(true, 0));
        assertThat(DisclosureKernel.judgePool(nMin + 1, p)).isEqualTo(new PoolVerdict(true, 0));
    }

    @Test
    void poolSizeCannotBeNegative() {
        assertThatThrownBy(() -> DisclosureKernel.judgePool(-1, prdDefaults()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void poolVerdictMustBeConsistent() {
        assertThatThrownBy(() -> new PoolVerdict(true, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PoolVerdict(false, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PoolVerdict(false, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------ 门槛之间的关系

    @Test
    void prdDefaultsAreAccepted() {
        assertThatCode(Fixtures::prdDefaults).doesNotThrowAnyException();
    }

    @Test
    void kMustNotExceedNMin() {
        assertThatCode(() -> params(20, 20, 50, 80, "1", CONTRIBUTOR_BANDS, 20, 50, 80)).doesNotThrowAnyException();
        assertThatThrownBy(() -> params(20, 21, 50, 80, "1", CONTRIBUTOR_BANDS, 21, 50, 80))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("N_min");
    }

    @Test
    void kPriceMustNotBeLowerThanK() {
        assertThatCode(() -> params(20, 5, 50, 80, "1", CONTRIBUTOR_BANDS, 5, 50, 80)).doesNotThrowAnyException();
        assertThatThrownBy(() -> params(20, 5, 50, 80, "1", CONTRIBUTOR_BANDS, 4, 50, 80))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("k_价");
    }

    @Test
    void kBelowTwoIsRejected() {
        // k = 1 等于允许单家企业的数据露出去
        assertThatCode(() -> params(20, 2, 50, 100, "1", CONTRIBUTOR_BANDS, 2, 50, 100)).doesNotThrowAnyException();
        assertThatThrownBy(() -> params(20, 1, 50, 80, "1", CONTRIBUTOR_BANDS, 8, 50, 80))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> params(20, 0, 50, 80, "1", CONTRIBUTOR_BANDS, 8, 50, 80))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> params(20, -5, 50, 80, "1", CONTRIBUTOR_BANDS, 8, 50, 80))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CellThresholds(1, 50, 80)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void nMinMustBePositive() {
        assertThatThrownBy(() -> params(0, 5, 50, 80, "1", CONTRIBUTOR_BANDS, 8, 50, 80))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void dominance1MustNotExceedDominance2() {
        assertThatCode(() -> params(20, 5, 80, 80, "1", CONTRIBUTOR_BANDS, 8, 50, 80)).doesNotThrowAnyException();
        assertThatThrownBy(() -> params(20, 5, 81, 80, "1", CONTRIBUTOR_BANDS, 8, 50, 80))
                .isInstanceOf(IllegalArgumentException.class);
        // 价格的两个优势度也一样
        assertThatCode(() -> params(20, 5, 50, 80, "1", CONTRIBUTOR_BANDS, 8, 80, 80)).doesNotThrowAnyException();
        assertThatThrownBy(() -> params(20, 5, 50, 80, "1", CONTRIBUTOR_BANDS, 8, 81, 80))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest(name = "优势度 {0}%、{1}% 讲不通")
    @CsvSource({"0,80", "-1,80", "50,101", "101,101", "0,0", "50,0"})
    void dominanceMustBeAPercentage(int dominance1, int dominance2) {
        assertThatThrownBy(() -> params(20, 5, dominance1, dominance2, "1", CONTRIBUTOR_BANDS, 8, 50, 80))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> params(20, 5, 50, 80, "1", CONTRIBUTOR_BANDS, 8, dominance1, dominance2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CellThresholds(5, dominance1, dominance2))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tonnageRoundingMustBeAWholeNumberOfTonnes() {
        for (String ok : new String[] {"1", "10", "100"}) {
            assertThat(params(20, 5, 50, 80, ok, CONTRIBUTOR_BANDS, 8, 50, 80).tonnageRoundingRule().step())
                    .isEqualByComparingTo(new BigDecimal(ok));
        }
        for (String bad : new String[] {"0", "-1", "0.1", "0.5", "1.5", "吨", ""}) {
            assertThatThrownBy(() -> params(20, 5, 50, 80, bad, CONTRIBUTOR_BANDS, 8, 50, 80))
                    .as("吨位修约 %s", bad).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> params(20, 5, 50, 80, null, CONTRIBUTOR_BANDS, 8, 50, 80))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void contributorBandsMustBeAValidTable() {
        assertThatThrownBy(() -> params(20, 5, 50, 80, "1", List.of(), 8, 50, 80))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> params(20, 5, 50, 80, "1", List.of(10, 5), 8, 50, 80))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> params(20, 5, 50, 80, "1", null, 8, 50, 80))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void paramsDoNotChangeWhenTheCallersListChanges() {
        List<Integer> bands = new ArrayList<>(List.of(5, 10, 20, 50));
        DisclosureParams p = params(20, 5, 50, 80, "1", bands, 8, 50, 80);
        bands.set(0, 1);
        assertThat(p.contributorBands()).containsExactly(5, 10, 20, 50);
        assertThatThrownBy(() -> p.contributorBands().add(99)).isInstanceOf(UnsupportedOperationException.class);
    }

    // ------------------------------------------------------------ 聚合结果自身要对得上

    @Test
    void statsMustBeInternallyConsistent() {
        Measure m = Measure.salesTonnage();
        BigDecimal zero = BigDecimal.ZERO;
        // 没有贡献企业时四个量都是零
        assertThatCode(() -> new CellStats(m, zero, 0, zero, zero)).doesNotThrowAnyException();
        assertThatThrownBy(() -> new CellStats(m, new BigDecimal("10"), 0, zero, zero))
                .isInstanceOf(IllegalArgumentException.class);
        // 贡献企业数不能是负数
        assertThatThrownBy(() -> new CellStats(m, zero, -1, zero, zero)).isInstanceOf(IllegalArgumentException.class);
        // 只有一家时，合计、最大值、前两大之和是同一个数
        assertThatCode(() -> new CellStats(m, new BigDecimal("10"), 1, new BigDecimal("10"), new BigDecimal("10")))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> new CellStats(m, new BigDecimal("10"), 1, new BigDecimal("6"), new BigDecimal("10")))
                .isInstanceOf(IllegalArgumentException.class);
        // 第二大不能比最大的还大
        assertThatThrownBy(() -> new CellStats(m, new BigDecimal("100"), 5, new BigDecimal("10"), new BigDecimal("40")))
                .isInstanceOf(IllegalArgumentException.class);
        // 合计 1000、五家、最大一家只有 10：对不上（五家每家最多 10，合计最多 50）
        assertThatThrownBy(() -> new CellStats(m, new BigDecimal("1000"), 5, new BigDecimal("10"), new BigDecimal("20")))
                .isInstanceOf(IllegalArgumentException.class);
        // 有贡献企业时最大值不能是零
        assertThatThrownBy(() -> new CellStats(m, zero, 3, zero, zero)).isInstanceOf(IllegalArgumentException.class);
        // 最大值、前两大之和不能是负数
        assertThatThrownBy(() -> new CellStats(m, new BigDecimal("-10"), 1, new BigDecimal("-10"), new BigDecimal("-10")))
                .isInstanceOf(IllegalArgumentException.class);
        // 对得上的
        assertThatCode(() -> new CellStats(m, new BigDecimal("50"), 5, new BigDecimal("10"), new BigDecimal("20")))
                .doesNotThrowAnyException();
    }

    @Test
    void understatedLargestContributorCannotSlipThrough() {
        // 预聚合的行如果把最大值写小了（合计 1000、六家、最大一家写成 100），按写的数看优势度是过的；
        // 这样的行六家加起来最多 600，和合计对不上，建不出来，也就判不了
        assertThatThrownBy(() -> new CellStats(Measure.salesTonnage(), new BigDecimal("1000"), 6,
                new BigDecimal("100"), new BigDecimal("200"))).isInstanceOf(IllegalArgumentException.class);
    }
}
