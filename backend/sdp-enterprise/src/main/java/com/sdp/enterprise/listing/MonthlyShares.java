package com.sdp.enterprise.listing;

import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 一家企业一个月上传数据的大类分布，申报核对的输入（DQ-28）。只有比例，没有数量和金额；
 * 由数据处理那一侧（M2）按月算出来交给 {@link DeclarationCheckService#check}。
 *
 * @param month  哪个月
 * @param shares 这个月有数据的各个大类和占比；一个大类最多一行，这个月没有数据的大类不用给。整个月都没有数据就是空的
 */
public record MonthlyShares(YearMonth month, List<CategoryShare> shares) {

    public MonthlyShares {
        if (month == null) {
            throw new IllegalArgumentException("月份必填");
        }
        shares = List.copyOf(shares);
        Set<String> seen = new HashSet<>();
        for (CategoryShare share : shares) {
            if (!seen.add(share.categoryCode())) {
                throw new IllegalArgumentException("一个月里一个大类只能有一行：" + share.categoryCode());
            }
        }
    }

    /** 这个月有没有上传数据。 */
    public boolean hasData() {
        return !shares.isEmpty();
    }
}
