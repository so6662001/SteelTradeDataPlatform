package com.sdp.disclosure.jointcheck;

import com.sdp.disclosure.EnterpriseContribution;
import com.sdp.disclosure.rollup.RegionHierarchy;
import com.sdp.disclosure.rollup.RollupNode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * 耗时试算用的构造数据（T-M4-20）：表的行、列个数由调用方给（取自初始主数据），格子里的企业是造的，不是真实数据。
 *
 * <p>造法和 {@link Scenarios} 相同，只是地区可以各省的市数不一样、成员树可以是任意形状：
 * <ul>
 *   <li>企业的规模按对数正态取（中位数 100）；</li>
 *   <li>一家企业在几个最下级地区有货：1 + 指数分布（平均 reach − 1），向下取整；落在哪几个，越靠前的地区越容易被选中
 *       （下标 = 地区数 × 均匀随机数的 1.6 次方）；</li>
 *   <li>成员树上自上而下选：第一级每个成员以 pTop 的可能选中，以下各级每个成员以 pBelow 的可能选中，选到叶子为止；</li>
 *   <li>选中的每个叶子、企业所在的每个地区，以八成的可能有货，量是规模的 0.2 至 1.2 倍。</li>
 * </ul>
 * 这不是按真实分布拟合的，只为了让表里同时有够门槛和不够门槛的格子。
 */
final class TimingScenarios {

    private TimingScenarios() {
    }

    /**
     * @param cells          有数据的数据块数
     * @param medianPerCell  有数据的数据块里企业数的中位数
     * @param fewCells       有数据而企业数不到 5 的数据块数
     * @param contributions  “企业 × 数据块”的贡献条数
     */
    record Built(RegionHierarchy hierarchy, Map<String, RollupNode> trees, int leafRegions, int leaves,
                 int cells, int medianPerCell, int fewCells, long contributions) {
    }

    /**
     * @param citiesPerProvince 每个省的地级个数；withCities 为假时只用它的长度（只到省）
     * @param reach             一家企业平均在几个最下级地区有货
     */
    static Built build(long seed, List<Integer> citiesPerProvince, boolean withCities, SeedSizes.Shape shape,
                       int enterprises, double reach, double pTop, double pBelow) {
        Random random = new Random(seed);
        List<String> leafRegions = new ArrayList<>();
        Map<String, List<String>> children = new LinkedHashMap<>();
        List<String> provinceCodes = new ArrayList<>();
        for (int p = 1; p <= citiesPerProvince.size(); p++) {
            String province = String.format("P%02d", p);
            provinceCodes.add(province);
            if (!withCities) {
                leafRegions.add(province);
            } else {
                List<String> own = new ArrayList<>();
                for (int c = 1; c <= citiesPerProvince.get(p - 1); c++) {
                    own.add(String.format("%sC%02d", province, c));
                }
                children.put(province, own);
                leafRegions.addAll(own);
            }
        }
        children.put(Scenarios.TOP, provinceCodes);
        int regionCount = leafRegions.size();
        int leafCount = shape.leaves();
        // cells[地区][叶子] 里各企业的贡献；没有数据的是 null
        @SuppressWarnings("unchecked")
        List<EnterpriseContribution>[][] cells = new List[regionCount][leafCount];
        long contributions = 0;
        List<Integer> chosen = new ArrayList<>();
        for (int e = 1; e <= enterprises; e++) {
            double scale = Math.exp(random.nextGaussian()) * 100;
            List<Integer> where = new ArrayList<>();
            int count = 1 + (int) Math.floor(-Math.log(1 - random.nextDouble()) * (reach - 1));
            while (where.size() < Math.min(count, regionCount)) {
                int region = (int) Math.floor(regionCount * Math.pow(random.nextDouble(), 1.6));
                if (!where.contains(region)) {
                    where.add(region);
                }
            }
            chosen.clear();
            choose(shape, 0, new int[] {0}, random, pTop, pBelow, chosen);
            for (int leaf : chosen) {
                for (int region : where) {
                    if (random.nextDouble() < 0.8) {
                        long amount = Math.max(1, Math.round(scale * (0.2 + random.nextDouble())));
                        if (cells[region][leaf] == null) {
                            cells[region][leaf] = new ArrayList<>(4);
                        }
                        cells[region][leaf].add(new EnterpriseContribution(e, new BigDecimal(amount)));
                        contributions++;
                    }
                }
            }
        }
        int withData = 0;
        int few = 0;
        int[] sizes = new int[regionCount * leafCount];
        for (int r = 0; r < regionCount; r++) {
            for (int l = 0; l < leafCount; l++) {
                if (cells[r][l] != null) {
                    sizes[withData++] = cells[r][l].size();
                    few += cells[r][l].size() < 5 ? 1 : 0;
                }
            }
        }
        Arrays.sort(sizes, 0, withData);
        Map<String, RollupNode> trees = new TreeMap<>();
        for (int r = 0; r < regionCount; r++) {
            trees.put(leafRegions.get(r), node(shape, 1, cells[r], new int[] {0}));
        }
        if (withCities) {
            for (String province : provinceCodes) {
                trees.put(province, combine(trees, children.get(province)));
            }
        }
        trees.put(Scenarios.TOP, combine(trees, provinceCodes));
        return new Built(RegionHierarchy.of(children), trees, regionCount, leafCount, withData,
                withData == 0 ? 0 : sizes[withData / 2], few, contributions);
    }

    /** 自上而下选成员，把选中的叶子的下标记进 chosen。next 是下一个叶子的下标。 */
    private static void choose(SeedSizes.Shape node, int level, int[] next, Random random, double pTop,
                               double pBelow, List<Integer> chosen) {
        for (SeedSizes.Shape child : node.children()) {
            boolean picked = random.nextDouble() < (level == 0 ? pTop : pBelow);
            if (child.children().isEmpty()) {
                if (picked) {
                    chosen.add(next[0]);
                }
                next[0]++;
            } else if (picked) {
                choose(child, level + 1, next, random, pTop, pBelow, chosen);
            } else {
                next[0] += child.leaves();
            }
        }
    }

    private static RollupNode node(SeedSizes.Shape shape, long sortNo, List<EnterpriseContribution>[] cellsOfRegion,
                                   int[] next) {
        if (shape.children().isEmpty()) {
            List<EnterpriseContribution> rows = cellsOfRegion[next[0]++];
            return RollupNode.leaf(shape.name(), sortNo, Ledger.sales(rows == null ? List.of() : rows));
        }
        List<RollupNode> children = new ArrayList<>(shape.children().size());
        long at = 1;
        for (SeedSizes.Shape child : shape.children()) {
            children.add(node(child, at++, cellsOfRegion, next));
        }
        return RollupNode.branch(shape.name(), sortNo, children);
    }

    private static RollupNode combine(Map<String, RollupNode> trees, List<String> regions) {
        List<RollupNode> parts = new ArrayList<>();
        for (String region : regions) {
            parts.add(trees.get(region));
        }
        return RollupNode.combine(parts);
    }
}
