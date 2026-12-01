package com.sdp.disclosure.rollup;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.DisclosureKernel;
import com.sdp.disclosure.DisclosureParams;
import com.sdp.disclosure.EnterpriseContribution;
import com.sdp.disclosure.Measure;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 测试用的门槛和贡献。门槛是 PRD 08 第 7.1、7.2 节的建议值（k 5、优势度 50% 和 80%）；
 * “上卷保留成员数”PRD 没有给值，测试里用原型的示例值 2，另有用例专门测 1 和 3。
 */
final class RollupFixtures {

    static final int KEEP = 2;

    private RollupFixtures() {
    }

    static DisclosureParams disclosure() {
        return new DisclosureParams(20, 5, 50, 80, "1", List.of(5, 10, 20, 50), 8, 50, 80);
    }

    static RollupParams params() {
        return new RollupParams(disclosure(), KEEP);
    }

    static RollupParams params(int keep) {
        return new RollupParams(disclosure(), keep);
    }

    /** 从第 firstEnterprise 家企业起，依次每家一个数。 */
    static CellContributions sales(int firstEnterprise, String... amounts) {
        return cell(Measure.salesTonnage(), firstEnterprise, amounts);
    }

    static CellContributions cell(Measure measure, int firstEnterprise, String... amounts) {
        List<EnterpriseContribution> rows = new ArrayList<>();
        for (int i = 0; i < amounts.length; i++) {
            rows.add(new EnterpriseContribution(firstEnterprise + i, new BigDecimal(amounts[i])));
        }
        return CellContributions.of(measure, rows);
    }

    /** count 家企业（从第 firstEnterprise 家起），每家都是 amount。 */
    static CellContributions even(int firstEnterprise, int count, String amount) {
        String[] amounts = new String[count];
        java.util.Arrays.fill(amounts, amount);
        return sales(firstEnterprise, amounts);
    }

    static CellContributions none() {
        return CellContributions.empty(Measure.salesTonnage());
    }

    static GroupMember member(String key, long sortNo, CellContributions contributions) {
        return new GroupMember(key, sortNo, contributions);
    }

    static boolean passes(CellContributions contributions) {
        return DisclosureKernel.judge(DisclosureKernel.aggregate(contributions), disclosure()).disclosable();
    }

    static BigDecimal total(CellContributions contributions) {
        return DisclosureKernel.aggregate(contributions).total();
    }
}
