package com.sdp.disclosure.rollup;

import static com.sdp.disclosure.rollup.RollupFixtures.cell;
import static com.sdp.disclosure.rollup.RollupFixtures.even;
import static com.sdp.disclosure.rollup.RollupFixtures.params;
import static com.sdp.disclosure.rollup.RollupFixtures.total;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.Measure;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 各模板的固定路径（PRD 08 第 3.2 节，PV-77、PV-121）和沿路径建树。
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class RollupPathTest {

    private static final Path SEED = Path.of("..", "..", "deploy", "migration", "tidb", "biz",
            "V118__md_dim_seed.sql");

    private static DimMember member(String key, long sortNo) {
        return DimMember.of(key, sortNo);
    }

    private static RollupNode child(RollupNode node, String key) {
        return node.children().stream().filter(one -> one.key().equals(key)).findFirst().orElseThrow();
    }

    // ------------------------------------------------------------ 标准路径

    @Test
    void standardPaths_matchTheSeedRowsOfMdDimRollup() throws IOException {
        // 这个模块不能依赖主数据模块，所以读迁移脚本核对文字。脚本挪了地方、写法变了，这个测试会失败，
        // 到时候照新的写法改这里的读法，不能跳过
        Path file = Path.of(System.getProperty("basedir", System.getProperty("user.dir"))).resolve(SEED);
        assertThat(file).as("md_dim_rollup 的种子数据").isRegularFile();
        String sql = Files.readString(file, StandardCharsets.UTF_8);
        int start = sql.indexOf("INSERT INTO md_dim_rollup");
        assertThat(start).isGreaterThanOrEqualTo(0);
        String block = sql.substring(start, sql.indexOf(';', start));
        Matcher row = Pattern.compile("\\((\\d+), (\\d+), (\\d+), '([^']+)', '(\\w+)', '(\\w+)'\\)").matcher(block);
        Map<Long, List<PathLevel>> seeded = new LinkedHashMap<>();
        int rows = 0;
        while (row.find()) {
            rows++;
            seeded.computeIfAbsent(Long.parseLong(row.group(1)), ignored -> new ArrayList<>())
                    .add(new PathLevel(Integer.parseInt(row.group(2)), Integer.parseInt(row.group(3)), row.group(4),
                            Grain.valueOf(row.group(5)), Grain.valueOf(row.group(6))));
        }
        assertThat(rows).as("从迁移脚本读出来的行数").isEqualTo(17);

        Map<Long, RollupPath> standard = new LinkedHashMap<>();
        standard.put(7101L, StandardPaths.rebar());
        standard.put(7102L, StandardPaths.plate());
        standard.put(7103L, StandardPaths.pipe());
        standard.put(7104L, StandardPaths.section());
        standard.put(7105L, StandardPaths.other());
        assertThat(seeded.keySet()).isEqualTo(standard.keySet());
        for (Map.Entry<Long, RollupPath> entry : standard.entrySet()) {
            List<PathLevel> all = new ArrayList<>(entry.getValue().levels());
            all.addAll(entry.getValue().unusedLevels());
            assertThat(all).as("模板 " + entry.getKey()).containsExactlyInAnyOrderElementsOf(
                    seeded.get(entry.getKey()));
            // 种子数据里的行原样转过来也能建出同一条路径
            assertThat(RollupPath.of(seeded.get(entry.getKey())).levels()).isEqualTo(entry.getValue().levels());
        }
    }

    @Test
    void pipeAndPlate_goStraightFromActualValuesToTheProduct_withoutBands() {
        // PV-121：管材、板材按实际取值，路径上没有段，也没有并存层级
        for (RollupPath path : List.of(StandardPaths.pipe(), StandardPaths.plate())) {
            assertThat(path.depth()).isEqualTo(2);
            assertThat(path.unusedLevels()).isEmpty();
            for (PathLevel level : path.levels()) {
                assertThat(level.dim1Grain()).isNotEqualTo(Grain.BAND);
                assertThat(level.dim2Grain()).isNotEqualTo(Grain.BAND);
            }
        }
        assertThat(StandardPaths.pipe().toString()).contains("规格 × 壁厚", "品名");
    }

    @Test
    void section_usesOnlyTheSpecBranchOfTheCoexistingLevels() {
        // 〔自行决定：从严〕型材并存的“规格段 × 段”不提供：没有做 PV-114、PV-115 的联立检查
        RollupPath path = StandardPaths.section();
        assertThat(path.depth()).isEqualTo(3);
        assertThat(path.levels()).extracting(PathLevel::label)
                .containsExactly("规格 × 段", "规格（不分段）", "规格段（型号系列）", "品名");
        assertThat(path.unusedLevels()).extracting(PathLevel::label).containsExactly("规格段 × 段");

        RollupNode tree = path.tree("H 型钢", 1, List.of(
                new LeafFact(member("HW100", 10), member("HW 系列", 1), null, member("负差 3%", 30), even(1, 6, "10")),
                new LeafFact(member("HW100", 10), member("HW 系列", 1), null, member("负差 5%", 50), even(1, 6, "20")),
                new LeafFact(member("HN200", 20), member("HN 系列", 2), null, member("负差 3%", 30), even(1, 6, "30"))));
        assertThat(tree.children()).extracting(RollupNode::key).containsExactly("HW 系列", "HN 系列");
        RollupNode hw100 = child(child(tree, "HW 系列"), "HW100");
        assertThat(hw100.children()).extracting(RollupNode::key).containsExactly("负差 3%", "负差 5%");
        assertThat(total(hw100.contributions())).isEqualByComparingTo("180");
    }

    // ------------------------------------------------------------ 建树

    @Test
    void pipeTree_groupsWallsUnderTheirSpec_andAddsUpFromEnterprises() {
        RollupNode tree = StandardPaths.pipe().tree("焊管", 1, List.of(
                new LeafFact(member("DN50", 50), null, member("3.5", 30), null, even(1, 3, "10")),
                new LeafFact(member("DN50", 50), null, member("2.75", 10), null, even(1, 6, "10")),
                // 同一个格子给了两行：按企业相加，还是 3 家
                new LeafFact(member("DN50", 50), null, member("3.5", 30), null, even(1, 3, "5")),
                new LeafFact(member("DN40", 40), null, member("3.0", 20), null, even(1, 6, "10")),
                // 取值表之外的壁厚是普通成员（PV-123）
                new LeafFact(member("DN40", 40), null, member("其他壁厚", 9000), null, even(7, 1, "8"))));
        assertThat(tree.key()).isEqualTo("焊管");
        assertThat(tree.children()).extracting(RollupNode::key).containsExactly("DN40", "DN50");
        RollupNode dn50 = child(tree, "DN50");
        assertThat(dn50.children()).extracting(RollupNode::key).containsExactly("2.75", "3.5");
        assertThat(total(child(dn50, "3.5").contributions())).isEqualByComparingTo("45");
        assertThat(RollupFixtures.passes(child(dn50, "3.5").contributions())).isFalse();
        assertThat(total(dn50.contributions())).isEqualByComparingTo("105");
        assertThat(total(tree.contributions())).isEqualByComparingTo("173");
        assertThat(child(tree, "DN40").children()).extracting(RollupNode::key).containsExactly("3.0", "其他壁厚");
    }

    @Test
    void plateTree_goesFromThicknessToWidth() {
        RollupNode tree = StandardPaths.plate().tree("热轧板卷", 1, List.of(
                new LeafFact(member("2.0", 20), null, member("1250", 1250), null, even(1, 6, "10")),
                new LeafFact(member("2.0", 20), null, member("1500", 1500), null, even(1, 6, "10")),
                new LeafFact(member("5.75", 57), null, member("1500", 1500), null, even(1, 6, "10"))));
        assertThat(tree.children()).extracting(RollupNode::key).containsExactly("2.0", "5.75");
        assertThat(child(tree, "2.0").children()).extracting(RollupNode::key).containsExactly("1250", "1500");
    }

    @Test
    void rebarTree_keepsUnlistedSpecsAtTheBandLevelOnly() {
        // 建材里清单以外的规格只参与规格段及以上：没有“规格”这个成员，数据留在规格段，在规格一级不单独显示
        RollupNode tree = StandardPaths.rebar().tree("螺纹钢", 1, List.of(
                new LeafFact(member("Φ12", 12), member("Φ12-14", 1), null, null, even(1, 6, "10")),
                new LeafFact(member("Φ14", 14), member("Φ12-14", 1), null, null, even(1, 6, "20")),
                new LeafFact(member("Φ16", 16), member("Φ12-14", 1), null, null, even(1, 6, "30")),
                new LeafFact(null, member("Φ12-14", 1), null, null, even(20, 2, "5")),
                new LeafFact(member("Φ25", 25), member("Φ16-25", 2), null, null, even(1, 6, "10")),
                new LeafFact(member("Φ20", 20), member("Φ16-25", 2), null, null, even(1, 6, "10"))));
        RollupNode band = child(tree, "Φ12-14");
        assertThat(band.children()).extracting(RollupNode::key).containsExactly("Φ12", "Φ14", "Φ16");
        assertThat(total(band.residual())).isEqualByComparingTo("10");
        assertThat(total(band.contributions())).isEqualByComparingTo("370");

        // 判定时这部分数据并进这个规格段的“其他（合并披露）”，带上最小的可见规格
        ResolvedTree resolved = TreeRollup.resolve(tree, params());
        assertThat(resolved.isStandalone(NodePath.of("Φ12-14", "Φ12"))).isFalse();
        assertThat(resolved.isStandalone(NodePath.of("Φ12-14", "Φ14"))).isTrue();
        assertThat(total(resolved.node(NodePath.of("Φ12-14")).orElseThrow().other().orElseThrow()))
                .isEqualByComparingTo("70");
        RollupInvariants.assertTreeIsSafe(resolved);
    }

    @Test
    void otherTemplate_withoutDefinedBands_dropsTheBandLevel() {
        // “规格段（如已定义）”：品名没有定义规格段时去掉这一级
        RollupPath path = StandardPaths.other().without(2);
        assertThat(path.levels()).extracting(PathLevel::label).containsExactly("规格", "品名");
        assertThat(path.levels()).extracting(PathLevel::levelNo).containsExactly(1, 2);
        RollupNode tree = path.tree("钢绞线", 1, List.of(
                new LeafFact(member("15.2", 152), null, null, null, even(1, 6, "10")),
                new LeafFact(member("12.7", 127), null, null, null, even(1, 6, "10"))));
        assertThat(tree.children()).extracting(RollupNode::key).containsExactly("12.7", "15.2");

        // 不去掉这一级而又给不出规格段：数据只算到品名，在规格段一级不单独显示
        RollupNode stuck = StandardPaths.other().tree("钢绞线", 1, List.of(
                new LeafFact(member("15.2", 152), null, null, null, even(1, 6, "10"))));
        assertThat(stuck.isLeaf()).isTrue();
        assertThat(total(stuck.contributions())).isEqualByComparingTo("60");

        assertThat(StandardPaths.section().without(2).unusedLevels()).isEmpty();
        assertThatThrownBy(() -> StandardPaths.other().without(3)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StandardPaths.other().without(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void treeBuiltFromThePath_resolvesLikeAppendixCRowMerge() {
        // 附录 C“不分段：行内合并”，这一次从最细的格子沿管材的路径建树
        List<LeafFact> facts = new ArrayList<>();
        facts.add(new LeafFact(member("DN50", 50), null, member("2.75", 10), null, even(1, 6, "100")));
        facts.add(new LeafFact(member("DN50", 50), null, member("3.0", 20), null, even(1, 6, "30")));
        facts.add(new LeafFact(member("DN50", 50), null, member("3.5", 30), null, even(7, 2, "40")));
        facts.add(new LeafFact(member("DN50", 50), null, member("4.0", 40), null, even(1, 6, "50")));
        for (String wall : List.of("2.75", "3.0", "3.5")) {
            facts.add(new LeafFact(member("DN40", 40), null, member(wall, 10), null, even(1, 6, "10")));
            facts.add(new LeafFact(member("DN65", 65), null, member(wall, 10), null, even(1, 6, "20")));
        }
        ResolvedTree tree = TreeRollup.resolve(StandardPaths.pipe().tree("焊管", 1, facts), params());
        assertThat(tree.node(NodePath.of("DN50", "3.5")).orElseThrow().state()).isEqualTo(NodeState.MERGED);
        assertThat(tree.node(NodePath.of("DN50", "3.0")).orElseThrow().state()).isEqualTo(NodeState.MERGED);
        assertThat(tree.isStandalone(NodePath.of("DN50", "2.75"))).isTrue();
        assertThat(tree.isStandalone(NodePath.of("DN50", "4.0"))).isTrue();
        assertThat(tree.isStandalone(NodePath.of("DN40", "3.5"))).isTrue();
        RollupInvariants.assertTreeIsSafe(tree);
    }

    // ------------------------------------------------------------ 入参

    @Test
    void invalidPaths_areRejected() {
        PathLevel spec = new PathLevel(1, 1, "规格", Grain.VALUE, Grain.NONE);
        PathLevel band = new PathLevel(2, 1, "规格段", Grain.BAND, Grain.NONE);
        PathLevel product = new PathLevel(3, 1, "品名", Grain.ALL, Grain.NONE);
        assertThatThrownBy(() -> RollupPath.of(List.of())).hasMessageContaining("至少");
        assertThatThrownBy(() -> RollupPath.of(List.of(spec, product))).hasMessageContaining("连续");
        assertThatThrownBy(() -> RollupPath.of(List.of(spec, band))).hasMessageContaining("品名");
        assertThatThrownBy(() -> RollupPath.of(List.of(spec, band, product, band))).hasMessageContaining("只能有一个");
        // 往上没有变粗
        assertThatThrownBy(() -> RollupPath.of(List.of(spec, new PathLevel(2, 1, "规格", Grain.VALUE, Grain.NONE),
                product))).hasMessageContaining("粗");
        // 往上反而变细
        assertThatThrownBy(() -> RollupPath.of(List.of(new PathLevel(1, 1, "规格段", Grain.BAND, Grain.NONE),
                new PathLevel(2, 1, "规格", Grain.VALUE, Grain.NONE), product))).hasMessageContaining("粗");
        // 第二维度有的级有、有的级没有
        assertThatThrownBy(() -> RollupPath.of(List.of(new PathLevel(1, 1, "规格 × 壁厚", Grain.VALUE, Grain.VALUE),
                new PathLevel(2, 1, "品名", Grain.ALL, Grain.NONE)))).hasMessageContaining("第二维度");
        assertThatThrownBy(() -> RollupPath.of(List.of(spec, band, product,
                new PathLevel(4, 2, "多出来的", Grain.BAND, Grain.NONE)))).hasMessageContaining("并存");
        assertThatThrownBy(() -> new PathLevel(0, 1, "规格", Grain.VALUE, Grain.NONE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PathLevel(1, 1, "规格", Grain.NONE, Grain.NONE))
                .isInstanceOf(IllegalArgumentException.class);
        // 只有品名一级也是一条路径
        assertThat(RollupPath.of(List.of(new PathLevel(1, 1, "品名", Grain.ALL, Grain.NONE))).depth()).isZero();
    }

    @Test
    void invalidFacts_areRejected() {
        RollupPath pipe = StandardPaths.pipe();
        assertThatThrownBy(() -> pipe.tree("焊管", 1, List.of())).hasMessageContaining("没有数据");
        assertThatThrownBy(() -> pipe.tree("焊管", 1, List.of(
                new LeafFact(member("DN50", 50), null, member("3.5", 30), null, even(1, 6, "10")),
                new LeafFact(member("DN50", 51), null, member("3.0", 20), null, even(1, 6, "10")))))
                .hasMessageContaining("排序号");
        CellContributions inventory = cell(Measure.inventoryTonnage(), 1, "10");
        assertThatThrownBy(() -> pipe.tree("焊管", 1, List.of(
                new LeafFact(member("DN50", 50), null, member("3.5", 30), null, even(1, 6, "10")),
                new LeafFact(member("DN50", 50), null, member("3.0", 20), null, inventory))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LeafFact(member("DN50", 50), null, null, null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> member(" ", 1)).isInstanceOf(IllegalArgumentException.class);
    }
}
