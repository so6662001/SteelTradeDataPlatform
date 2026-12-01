package com.sdp.disclosure;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * 一个单元格在一个度量上的全部贡献：每家企业一个净额。不可变。
 *
 * <p>判定只认这份“单元格 + 企业”的数据。合并、上卷以后的格子用 {@link #combine} 把原来各格的贡献按企业
 * 加起来再重新聚合和判定，不能拿各格已经算好的 {@link CellStats} 去推（贡献企业数、最大值、前两大之和都不能相加）。
 *
 * <p>建的时候做两件事：同一家企业出现多行的先加成一行（两行不能算成两家）；净额为零的企业去掉
 * （贡献企业数只数有非零数据的企业）。
 */
public final class CellContributions {

    private final Measure measure;
    private final Map<Long, BigDecimal> amounts;

    private CellContributions(Measure measure, Map<Long, BigDecimal> amounts) {
        this.measure = measure;
        this.amounts = Collections.unmodifiableMap(amounts);
    }

    /**
     * @param measure       这些贡献的度量
     * @param contributions 第一级聚合的结果；可以为空（这个格子没有数据）
     */
    public static CellContributions of(Measure measure, Collection<EnterpriseContribution> contributions) {
        Objects.requireNonNull(measure, "度量不能为空");
        Objects.requireNonNull(contributions, "贡献不能为空");
        Map<Long, BigDecimal> sums = new TreeMap<>();
        for (EnterpriseContribution contribution : contributions) {
            Objects.requireNonNull(contribution, "贡献里不能有空的行");
            sums.merge(contribution.enterpriseId(), contribution.amount(), BigDecimal::add);
        }
        return new CellContributions(measure, dropZeros(sums));
    }

    /** 没有数据的格子。 */
    public static CellContributions empty(Measure measure) {
        Objects.requireNonNull(measure, "度量不能为空");
        return new CellContributions(measure, new TreeMap<>());
    }

    /**
     * 把几个格子合成一个格子：同一家企业的贡献相加。合并、上卷、“其他（合并披露）”都用它，合完以后重新聚合和判定。
     *
     * @throws IllegalArgumentException 度量不同（销量和库存、吨位和数量、不同的数量单位）时：这些不能相加
     */
    public static CellContributions combine(Collection<CellContributions> cells) {
        Objects.requireNonNull(cells, "要合并的格子不能为空");
        if (cells.isEmpty()) {
            throw new IllegalArgumentException("至少要有一个格子");
        }
        Measure measure = null;
        Map<Long, BigDecimal> sums = new TreeMap<>();
        for (CellContributions cell : cells) {
            Objects.requireNonNull(cell, "要合并的格子里不能有空的");
            if (measure == null) {
                measure = cell.measure;
            } else {
                requireSameMeasure(measure, cell.measure);
            }
            for (Map.Entry<Long, BigDecimal> entry : cell.amounts.entrySet()) {
                sums.merge(entry.getKey(), entry.getValue(), BigDecimal::add);
            }
        }
        return new CellContributions(measure, dropZeros(sums));
    }

    /**
     * 这个格子减去另一个格子：同一家企业的贡献相减。用在“上级地区的数减去各可见下级的数”（PV-132）、
     * “回补前后同一个格子的差”（PV-134）这类检查上，减出来的贡献照样重新聚合和判定。
     *
     * @throws IllegalArgumentException 度量不同时
     */
    public CellContributions minus(CellContributions other) {
        Objects.requireNonNull(other, "被减去的格子不能为空");
        requireSameMeasure(measure, other.measure);
        Map<Long, BigDecimal> result = new TreeMap<>(amounts);
        for (Map.Entry<Long, BigDecimal> entry : other.amounts.entrySet()) {
            result.merge(entry.getKey(), entry.getValue().negate(), BigDecimal::add);
        }
        return new CellContributions(measure, dropZeros(result));
    }

    public Measure measure() {
        return measure;
    }

    /** 没有任何一家企业有非零数据。 */
    public boolean hasNoData() {
        return amounts.isEmpty();
    }

    /** 各企业的净额，只给内核自己聚合用；零已经去掉。 */
    Collection<BigDecimal> amounts() {
        return amounts.values();
    }

    private static void requireSameMeasure(Measure expected, Measure actual) {
        if (!expected.equals(actual)) {
            throw new IllegalArgumentException("度量不同的贡献不能合在一起：销量、库存、有价销量各算各的，"
                    + "吨位和数量不相加，不同的数量单位不相加");
        }
    }

    private static Map<Long, BigDecimal> dropZeros(Map<Long, BigDecimal> sums) {
        sums.values().removeIf(amount -> amount.signum() == 0);
        return sums;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CellContributions that) || !measure.equals(that.measure)
                || !amounts.keySet().equals(that.amounts.keySet())) {
            return false;
        }
        for (Map.Entry<Long, BigDecimal> entry : amounts.entrySet()) {
            if (entry.getValue().compareTo(that.amounts.get(entry.getKey())) != 0) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        int hash = measure.hashCode();
        for (Map.Entry<Long, BigDecimal> entry : amounts.entrySet()) {
            hash = 31 * hash + entry.getKey().hashCode();
            hash = 31 * hash + entry.getValue().stripTrailingZeros().hashCode();
        }
        return hash;
    }

    /** 单家企业的数量不进日志，所以不带出企业和数值。 */
    @Override
    public String toString() {
        return "CellContributions[" + measure + "，贡献已隐去]";
    }
}
