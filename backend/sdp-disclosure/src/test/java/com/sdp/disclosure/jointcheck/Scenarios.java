package com.sdp.disclosure.jointcheck;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.EnterpriseContribution;
import com.sdp.disclosure.Measure;
import com.sdp.disclosure.rollup.RegionHierarchy;
import com.sdp.disclosure.rollup.RollupNode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * 试算用的构造数据：一个品名（管材那样的两级：规格 → 规格 × 壁厚）、一个整周期、销量，全国 → 省（→ 市）。
 * 不是真实数据，也不是按真实分布拟合的：企业大小按对数正态取，企业落在哪些地区按“越靠前的地区越容易被选中”取，
 * 只为了让表里同时有够门槛和不够门槛的格子。
 */
final class Scenarios {

    static final String TOP = "CN";

    private Scenarios() {
    }

    /**
     * @param leafRegions 最下级地区的个数
     * @param leaves      最细成员的个数（规格数 × 每个规格的壁厚数）
     */
    record Scenario(String name, RegionHierarchy hierarchy, Map<String, RollupNode> trees, int leafRegions,
                    int leaves) {
    }

    /**
     * @param cities      每个省的地级市个数；0 表示只到省
     * @param enterprises 数据池里的企业数
     * @param reach       一家企业平均在几个最下级地区有货
     */
    static Scenario random(String name, long seed, int provinces, int cities, int specs, int walls,
                           int enterprises, double reach) {
        Random random = new Random(seed);
        List<String> leafRegions = new ArrayList<>();
        Map<String, List<String>> children = new LinkedHashMap<>();
        List<String> provinceCodes = new ArrayList<>();
        for (int p = 1; p <= provinces; p++) {
            String province = String.format("P%02d", p);
            provinceCodes.add(province);
            if (cities == 0) {
                leafRegions.add(province);
            } else {
                List<String> own = new ArrayList<>();
                for (int c = 1; c <= cities; c++) {
                    own.add(province + "C" + c);
                }
                children.put(province, own);
                leafRegions.addAll(own);
            }
        }
        children.put(TOP, provinceCodes);
        int regionCount = leafRegions.size();
        // cells[地区][规格][壁厚] 里各企业的贡献
        List<List<List<List<EnterpriseContribution>>>> cells = new ArrayList<>();
        for (int r = 0; r < regionCount; r++) {
            List<List<List<EnterpriseContribution>>> bySpec = new ArrayList<>();
            for (int s = 0; s < specs; s++) {
                List<List<EnterpriseContribution>> byWall = new ArrayList<>();
                for (int w = 0; w < walls; w++) {
                    byWall.add(new ArrayList<>());
                }
                bySpec.add(byWall);
            }
            cells.add(bySpec);
        }
        for (int e = 1; e <= enterprises; e++) {
            double scale = Math.exp(random.nextGaussian()) * 100;
            List<Integer> where = new ArrayList<>();
            int count = 1 + (int) Math.floor(-Math.log(1 - random.nextDouble()) * (reach - 1));
            while (where.size() < Math.min(count, regionCount)) {
                // 越靠前的地区越容易被选中
                int region = (int) Math.floor(regionCount * Math.pow(random.nextDouble(), 1.6));
                if (!where.contains(region)) {
                    where.add(region);
                }
            }
            for (int s = 0; s < specs; s++) {
                if (random.nextDouble() >= 0.6) {
                    continue;
                }
                for (int w = 0; w < walls; w++) {
                    if (random.nextDouble() >= 0.5) {
                        continue;
                    }
                    for (int region : where) {
                        if (random.nextDouble() < 0.8) {
                            long amount = Math.max(1, Math.round(scale * (0.2 + random.nextDouble())));
                            cells.get(region).get(s).get(w).add(new EnterpriseContribution(e, new BigDecimal(amount)));
                        }
                    }
                }
            }
        }
        Map<String, RollupNode> trees = new TreeMap<>();
        for (int r = 0; r < regionCount; r++) {
            List<RollupNode> specNodes = new ArrayList<>();
            for (int s = 0; s < specs; s++) {
                List<RollupNode> wallNodes = new ArrayList<>();
                for (int w = 0; w < walls; w++) {
                    wallNodes.add(RollupNode.leaf(String.format("W%02d", w + 1), w + 1,
                            CellContributions.of(Measure.salesTonnage(), cells.get(r).get(s).get(w))));
                }
                specNodes.add(RollupNode.branch(String.format("S%02d", s + 1), s + 1, wallNodes));
            }
            trees.put(leafRegions.get(r), RollupNode.branch("品名", 1, specNodes));
        }
        if (cities > 0) {
            for (String province : provinceCodes) {
                trees.put(province, combine(trees, children.get(province)));
            }
        }
        trees.put(TOP, combine(trees, provinceCodes));
        return new Scenario(name, RegionHierarchy.of(children), trees, regionCount, specs * walls);
    }

    private static RollupNode combine(Map<String, RollupNode> trees, List<String> regions) {
        List<RollupNode> parts = new ArrayList<>();
        for (String region : regions) {
            parts.add(trees.get(region));
        }
        return RollupNode.combine(parts);
    }
}
