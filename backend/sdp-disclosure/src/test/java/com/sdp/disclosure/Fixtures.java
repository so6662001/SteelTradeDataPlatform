package com.sdp.disclosure;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 测试用的门槛和贡献。门槛的默认值是 PRD 08 第 7.1、7.2 节的建议值；
 * {@code ParamCodesMatchPlatformParamsTest} 核对它们和参数中心登记的默认值一致。
 */
final class Fixtures {

    /** 测试里编的企业标识从这里起（这条线专用的一段）。 */
    static final long FIRST_ENTERPRISE_ID = 9_650_001L;

    static final int N_MIN = 20;
    static final int K = 5;
    static final int DOMINANCE_1 = 50;
    static final int DOMINANCE_2 = 80;
    static final String TONNAGE_ROUNDING = "1";
    static final List<Integer> CONTRIBUTOR_BANDS = List.of(5, 10, 20, 50);
    static final int K_PRICE = 8;
    static final int PRICE_DOMINANCE_1 = 50;
    static final int PRICE_DOMINANCE_2 = 80;

    private Fixtures() {
    }

    /** PRD 的建议值。 */
    static DisclosureParams prdDefaults() {
        return new DisclosureParams(N_MIN, K, DOMINANCE_1, DOMINANCE_2, TONNAGE_ROUNDING, CONTRIBUTOR_BANDS,
                K_PRICE, PRICE_DOMINANCE_1, PRICE_DOMINANCE_2);
    }

    /** 只改量指标的三个门槛，其余用建议值（k_价跟着 k 抬高，免得低于 k）。 */
    static DisclosureParams volume(int k, int dominance1, int dominance2) {
        return new DisclosureParams(Math.max(N_MIN, k), k, dominance1, dominance2, TONNAGE_ROUNDING, CONTRIBUTOR_BANDS,
                Math.max(K_PRICE, k), PRICE_DOMINANCE_1, PRICE_DOMINANCE_2);
    }

    /** 只改价格的三个门槛。 */
    static DisclosureParams price(int kPrice, int dominance1, int dominance2) {
        return new DisclosureParams(N_MIN, K, DOMINANCE_1, DOMINANCE_2, TONNAGE_ROUNDING, CONTRIBUTOR_BANDS,
                kPrice, dominance1, dominance2);
    }

    /** 每个数是一家企业的净额，企业标识依次编。 */
    static CellContributions cell(Measure measure, String... amounts) {
        List<EnterpriseContribution> rows = new ArrayList<>();
        for (int i = 0; i < amounts.length; i++) {
            rows.add(new EnterpriseContribution(FIRST_ENTERPRISE_ID + i, new BigDecimal(amounts[i])));
        }
        return CellContributions.of(measure, rows);
    }

    static CellContributions sales(String... amounts) {
        return cell(Measure.salesTonnage(), amounts);
    }

    static CellContributions inventory(String... amounts) {
        return cell(Measure.inventoryTonnage(), amounts);
    }

    static CellContributions pricedSales(String... amounts) {
        return cell(Measure.pricedSalesTonnage(), amounts);
    }

    /** n 家企业，每家都是同一个数。 */
    static String[] repeat(String amount, int n) {
        String[] amounts = new String[n];
        Arrays.fill(amounts, amount);
        return amounts;
    }

    /** 把几组数接成一组。 */
    static String[] concat(String[]... groups) {
        List<String> all = new ArrayList<>();
        for (String[] group : groups) {
            all.addAll(List.of(group));
        }
        return all.toArray(String[]::new);
    }

    static Verdict judgeSales(DisclosureParams params, String... amounts) {
        return DisclosureKernel.judge(DisclosureKernel.aggregate(sales(amounts)), params);
    }
}
