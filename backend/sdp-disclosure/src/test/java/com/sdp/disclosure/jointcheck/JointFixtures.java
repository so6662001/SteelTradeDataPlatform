package com.sdp.disclosure.jointcheck;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.DisclosureKernel;
import com.sdp.disclosure.DisclosureParams;
import com.sdp.disclosure.EnterpriseContribution;
import com.sdp.disclosure.Measure;
import com.sdp.disclosure.rollup.RollupParams;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * T-M4-19 试算用的门槛和贡献。门槛和 {@code RollupFixtures} 相同（数据池 20、k 5、优势度 50% 和 80%），
 * “上卷保留成员数”用业务方 2026-12-01 定的 3。数据都是构造的，不是真实数据。
 */
final class JointFixtures {

    static final int KEEP = 3;

    private JointFixtures() {
    }

    static DisclosureParams disclosure() {
        return new DisclosureParams(20, 5, 50, 80, "1", List.of(5, 10, 20, 50), 8, 50, 80);
    }

    static RollupParams params() {
        return new RollupParams(disclosure(), KEEP);
    }

    /** 从第 firstEnterprise 家企业起，依次每家一个数。 */
    static CellContributions sales(int firstEnterprise, String... amounts) {
        List<EnterpriseContribution> rows = new ArrayList<>();
        for (int i = 0; i < amounts.length; i++) {
            rows.add(new EnterpriseContribution(firstEnterprise + i, new BigDecimal(amounts[i])));
        }
        return CellContributions.of(Measure.salesTonnage(), rows);
    }

    /** count 家企业（从第 firstEnterprise 家起），每家都是 amount。 */
    static CellContributions some(int firstEnterprise, int count, String amount) {
        String[] amounts = new String[count];
        Arrays.fill(amounts, amount);
        return sales(firstEnterprise, amounts);
    }

    static CellContributions none() {
        return CellContributions.empty(Measure.salesTonnage());
    }

    static CellContributions sum(List<CellContributions> cells) {
        return cells.isEmpty() ? none() : CellContributions.combine(cells);
    }

    static boolean passes(CellContributions contributions) {
        return DisclosureKernel.judge(DisclosureKernel.aggregate(contributions), disclosure()).disclosable();
    }

    static BigDecimal total(CellContributions contributions) {
        return DisclosureKernel.aggregate(contributions).total();
    }
}
