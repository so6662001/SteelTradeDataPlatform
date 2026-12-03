package com.sdp.disclosure.jointcheck;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.EnterpriseContribution;
import com.sdp.disclosure.Measure;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 试算用的账本：记下每一份贡献是由哪些企业、各多少组成的。
 *
 * <p>{@link CellContributions} 有意不把各企业的数给包外的代码（免得进日志），试算代码又不能改 {@code src/main}，
 * 所以构造数据时在这里另记一份，按贡献的值查。正式实现放在 {@code sdp-disclosure} 包里，直接取，不需要这个类。
 * 这里记的都是构造的数，不打印。
 */
final class Ledger {

    private static final Map<CellContributions, Map<Long, BigDecimal>> ENTRIES = new ConcurrentHashMap<>();

    private Ledger() {
    }

    /** 造一份销量吨位的贡献并记下它的组成。同一家企业的多笔相加，净额是零的不算。 */
    static CellContributions sales(Collection<EnterpriseContribution> rows) {
        Map<Long, BigDecimal> detail = new TreeMap<>();
        for (EnterpriseContribution row : rows) {
            detail.merge(row.enterpriseId(), row.amount(), BigDecimal::add);
        }
        detail.values().removeIf(amount -> amount.signum() == 0);
        CellContributions cell = CellContributions.of(Measure.salesTonnage(), rows);
        ENTRIES.putIfAbsent(cell, Collections.unmodifiableMap(detail));
        return cell;
    }

    /** 清空。跑很多张表的试算在两张表之间调，免得越记越多。 */
    static void reset() {
        ENTRIES.clear();
    }

    /**
     * 一份贡献的组成。
     *
     * @throws IllegalStateException 不是经 {@link #sales} 造出来的
     */
    static Map<Long, BigDecimal> detail(CellContributions cell) {
        if (cell.hasNoData()) {
            return Map.of();
        }
        Map<Long, BigDecimal> detail = ENTRIES.get(cell);
        if (detail == null) {
            throw new IllegalStateException("这份贡献没有记账：试算里的贡献都要经 Ledger.sales 造");
        }
        return detail;
    }
}
