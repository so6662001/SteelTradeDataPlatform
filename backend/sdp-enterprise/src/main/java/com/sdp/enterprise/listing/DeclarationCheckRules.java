package com.sdp.enterprise.listing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 申报核对的判断（DQ-28）：拿企业申报的经营大类和它最近连续几个月上传数据的大类分布比。纯计算，不读库。
 *
 * <ul>
 *   <li>看的是给进来的月份里最新的那个月往前数的连续 N 个自然月（N 是参数“申报核对的阈值（连续月数）”）。</li>
 *   <li>这 N 个月每个月都要有上传数据才核对：有一个月没有给，或者那个月整个没有数据，就不下结论
 *       （企业整月不上传是报送的问题，不是申报的问题）。</li>
 *   <li>“上传了没有申报的大类”：一个没有申报的大类，在这 N 个月里每个月的占比都达到阈值（参数“申报核对的阈值（占比）”）。</li>
 *   <li>“申报的大类没有数据”：一个申报了的大类，在这 N 个月里每个月都没有数据。</li>
 *   <li>大类分布：这 N 个月各月占比的平均，保留一位小数，高的在前。</li>
 * </ul>
 */
public final class DeclarationCheckRules {

    private DeclarationCheckRules() {
    }

    /**
     * 一次核对的结论。
     *
     * @param evaluated       这次有没有下结论；没有（月份不够、有的月没有数据、企业没有申报）时别的都是空的
     * @param months          看的是连续几个月
     * @param noDataCodes     申报了但这几个月一直没有数据的大类
     * @param undeclaredCodes 没有申报但这几个月每个月的占比都达到阈值的大类
     * @param distribution    这几个月的大类分布，占比高的在前
     */
    public record Finding(boolean evaluated, int months, List<String> noDataCodes, List<String> undeclaredCodes,
            List<CategoryShare> distribution) {

        public Finding {
            noDataCodes = List.copyOf(noDataCodes);
            undeclaredCodes = List.copyOf(undeclaredCodes);
            distribution = List.copyOf(distribution);
        }

        static Finding notEvaluated(int months) {
            return new Finding(false, months, List.of(), List.of(), List.of());
        }

        /** 有没有对不上的地方。 */
        public boolean mismatched() {
            return !noDataCodes.isEmpty() || !undeclaredCodes.isEmpty();
        }
    }

    /**
     * @param declaredCodes 企业现在申报的经营大类
     * @param months        各月的大类分布，顺序不限，同一个月只能给一次
     * @param thresholdMonths 连续几个月，至少 1
     * @param sharePercent  占比阈值（百分比），0 到 100
     */
    public static Finding evaluate(Collection<String> declaredCodes, Collection<MonthlyShares> months,
            int thresholdMonths, int sharePercent) {
        if (thresholdMonths < 1) {
            throw new IllegalArgumentException("连续月数至少是 1");
        }
        if (sharePercent < 0 || sharePercent > 100) {
            throw new IllegalArgumentException("占比阈值要在 0 到 100 之间");
        }
        Map<YearMonth, MonthlyShares> byMonth = new LinkedHashMap<>();
        for (MonthlyShares month : months) {
            if (byMonth.put(month.month(), month) != null) {
                throw new IllegalArgumentException("同一个月只能给一次：" + month.month());
            }
        }
        if (declaredCodes.isEmpty() || byMonth.isEmpty()) {
            return Finding.notEvaluated(thresholdMonths);
        }
        YearMonth latest = byMonth.keySet().stream().max(Comparator.naturalOrder()).orElseThrow();
        List<MonthlyShares> window = new ArrayList<>();
        for (int back = 0; back < thresholdMonths; back++) {
            MonthlyShares month = byMonth.get(latest.minusMonths(back));
            if (month == null || !month.hasData()) {
                return Finding.notEvaluated(thresholdMonths);
            }
            window.add(month);
        }

        BigDecimal threshold = BigDecimal.valueOf(sharePercent);
        Set<String> declared = new LinkedHashSet<>(declaredCodes);
        // 每个大类：在几个月里有数据、在几个月里达到阈值、各月占比的和
        Map<String, int[]> counts = new LinkedHashMap<>();
        Map<String, BigDecimal> sums = new LinkedHashMap<>();
        for (MonthlyShares month : window) {
            for (CategoryShare share : month.shares()) {
                int[] count = counts.computeIfAbsent(share.categoryCode(), code -> new int[2]);
                if (share.percent().signum() > 0) {
                    count[0]++;
                }
                if (share.percent().compareTo(threshold) >= 0 && share.percent().signum() > 0) {
                    count[1]++;
                }
                sums.merge(share.categoryCode(), share.percent(), BigDecimal::add);
            }
        }
        List<String> noData = declared.stream()
                .filter(code -> !counts.containsKey(code) || counts.get(code)[0] == 0).toList();
        List<String> undeclared = counts.entrySet().stream()
                .filter(entry -> !declared.contains(entry.getKey()) && entry.getValue()[1] == thresholdMonths)
                .map(Map.Entry::getKey).sorted().toList();
        List<CategoryShare> distribution = sums.entrySet().stream()
                .map(entry -> new CategoryShare(entry.getKey(),
                        entry.getValue().divide(BigDecimal.valueOf(thresholdMonths), 1, RoundingMode.HALF_UP)))
                .sorted(Comparator.comparing(CategoryShare::percent).reversed()
                        .thenComparing(CategoryShare::categoryCode))
                .toList();
        return new Finding(true, thresholdMonths, noData, undeclared, distribution);
    }
}
