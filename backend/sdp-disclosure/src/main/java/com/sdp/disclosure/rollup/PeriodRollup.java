package com.sdp.disclosure.rollup;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 时间方向的处理，只有一个地区时用（PRD 08 第 1.1 节第 11 步，PV-86、PV-127、PV-133 第 4 点）。
 * 分地区查看时用 {@link RegionalRollup#resolveSeries}、{@link RegionalRollup#resolveRange}，
 * 那里把地区方向的检查一起做了；这里是它们在“没有上下级关系”时的简写，规则完全相同。
 */
public final class PeriodRollup {

    private static final String ONLY_REGION = "-";

    private PeriodRollup() {
    }

    /**
     * 一条时间序列：各时间点用同一组单独显示的格子，取各时间点里最粗的。
     *
     * @param periods 各时间点的树（同一个品名、同一个度量），按时间先后
     * @return 各时间点的结果，和入参一一对应
     */
    public static List<ResolvedTree> resolveSeries(List<RollupNode> periods, RollupParams params) {
        List<ResolvedTree> trees = new ArrayList<>();
        for (RegionalResult result : RegionalRollup.resolveSeries(RegionHierarchy.none(), wrap(periods), params)) {
            trees.add(result.tree(ONLY_REGION).orElseThrow());
        }
        return trees;
    }

    /**
     * 跨多个整周期的范围：逐个周期判定，有一个周期不单独显示的格子在这个范围里不单独显示。
     *
     * @param periods 范围里每个整周期的树
     */
    public static RangeOutcome resolveRange(List<RollupNode> periods, RollupParams params) {
        RegionalRollup.RangeResult result = RegionalRollup.resolveRange(RegionHierarchy.none(), wrap(periods),
                params);
        List<ResolvedTree> trees = new ArrayList<>();
        for (RegionalResult period : result.periods()) {
            trees.add(period.tree(ONLY_REGION).orElseThrow());
        }
        return new RangeOutcome(trees, result.range().tree(ONLY_REGION).orElseThrow());
    }

    /**
     * 跨周期范围的结果。
     *
     * @param periods 各个周期单独查询时的结果
     * @param range   整个范围的结果
     */
    public record RangeOutcome(List<ResolvedTree> periods, ResolvedTree range) {

        public RangeOutcome {
            periods = List.copyOf(periods);
            Objects.requireNonNull(range, "范围的结果不能为空");
        }
    }

    private static List<Map<String, RollupNode>> wrap(List<RollupNode> periods) {
        Objects.requireNonNull(periods, "各时间点的树不能为空");
        List<Map<String, RollupNode>> wrapped = new ArrayList<>();
        for (RollupNode period : periods) {
            wrapped.add(Map.of(ONLY_REGION, Objects.requireNonNull(period, "时间点的树不能为空")));
        }
        return wrapped;
    }
}
