package com.sdp.disclosure.jointcheck;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.DisclosureParams;
import com.sdp.disclosure.rollup.GroupMember;
import com.sdp.disclosure.rollup.GroupOutcome;
import com.sdp.disclosure.rollup.SiblingGroup;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 品名一级的一张交叉表（探查 OQ-303、OQ-320 用）：行是地区，列是另一个维度的成员（品名、品牌、客户类型、流向地……）。
 * 发布的数：每个单独显示的格子、每行的合计（地区 × 上一级）、每列的合计（全国 × 成员）、总计，合计自己够门槛才发布。
 *
 * <p>哪些格子单独显示，照 PRD 08 第 1.1 节第 7、9 步用现有的 {@link SiblingGroup#resolveSupplementary} 逐条线判定。
 * PRD 没有写一个格子同时在行、列两条线上时怎么办，这里两种读法都做：
 * <ul>
 *   <li>{@link Mode#PER_VIEW}：按行看和按列看各自做补充屏蔽，互不相干；一个格子只要在一种看法里单独显示，它的数就发布了；</li>
 *   <li>{@link Mode#CONSISTENT}：一个格子在任何一条线上不单独显示，在所有看法里都不显示，两个方向反复做到不再变化。
 *       这是逐条线检查里最严的做法。</li>
 * </ul>
 */
final class CrossTable {

    enum Mode { PER_VIEW, CONSISTENT }

    private final CellContributions[][] cells;
    private final int rows;
    private final int cols;
    private final boolean[][] shown;
    private final DisclosureParams params;
    private final boolean grandShown;
    private final boolean[] rowTotalShown;
    private final boolean[] colTotalShown;

    private CrossTable(CellContributions[][] cells, DisclosureParams params, Mode mode, boolean publishRowTotals,
                       boolean publishColTotals, boolean[][] forced) {
        this.cells = cells;
        this.params = params;
        this.rows = cells.length;
        this.cols = cells[0].length;
        List<CellContributions> rowTotals = new ArrayList<>();
        List<CellContributions> colTotals = new ArrayList<>();
        for (int i = 0; i < rows; i++) {
            rowTotals.add(JointFixtures.sum(line(i, true)));
        }
        for (int j = 0; j < cols; j++) {
            colTotals.add(JointFixtures.sum(line(j, false)));
        }
        this.grandShown = passes(JointFixtures.sum(rowTotals));
        // 各行的合计、各列的合计自己也各是一条线（总计下面的各地区、各成员），同样做第 9 步。不发布的方向没有这条线
        this.rowTotalShown = publishRowTotals ? marginal(rowTotals) : new boolean[rows];
        this.colTotalShown = publishColTotals ? marginal(colTotals) : new boolean[cols];
        boolean[][] hidden = new boolean[rows][cols];
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                hidden[i][j] = !passes(cells[i][j]) || (forced != null && forced[i][j]);
                if (mode == Mode.CONSISTENT) {
                    // 最严的读法：合计不显示的线，它上面的格子都不显示（和品名以下“上一级不显示、下面都不显示”一样）
                    hidden[i][j] |= (publishRowTotals && !rowTotalShown[i]) || (publishColTotals && !colTotalShown[j]);
                }
            }
        }
        this.shown = new boolean[rows][cols];
        if (mode == Mode.CONSISTENT) {
            boolean changed = true;
            while (changed) {
                changed = false;
                for (int i = 0; i < rows; i++) {
                    changed |= settle(i, true, hidden, hidden);
                }
                for (int j = 0; j < cols; j++) {
                    changed |= settle(j, false, hidden, hidden);
                }
            }
            for (int i = 0; i < rows; i++) {
                for (int j = 0; j < cols; j++) {
                    shown[i][j] = !hidden[i][j];
                }
            }
        } else {
            if (!publishRowTotals || !publishColTotals) {
                throw new IllegalArgumentException("各看各的读法只在两个方向都出合计时有意义");
            }
            boolean[][] byRow = copy(hidden);
            boolean[][] byCol = copy(hidden);
            for (int i = 0; i < rows; i++) {
                settle(i, true, hidden, byRow);
            }
            for (int j = 0; j < cols; j++) {
                settle(j, false, hidden, byCol);
            }
            for (int i = 0; i < rows; i++) {
                for (int j = 0; j < cols; j++) {
                    shown[i][j] = !byRow[i][j] || !byCol[i][j];
                }
            }
        }
    }

    private boolean[] marginal(List<CellContributions> totals) {
        boolean[] result = new boolean[totals.size()];
        Set<String> standalone = new HashSet<>();
        if (grandShown) {
            List<GroupMember> members = new ArrayList<>();
            for (int at = 0; at < totals.size(); at++) {
                members.add(new GroupMember("m" + at, at, totals.get(at)));
            }
            standalone.addAll(SiblingGroup.resolveSupplementary(members, null, Set.of(), params).standalone());
        }
        for (int at = 0; at < totals.size(); at++) {
            result[at] = grandShown ? standalone.contains("m" + at) : passes(totals.get(at));
        }
        return result;
    }

    static CrossTable resolve(CellContributions[][] cells, DisclosureParams params, Mode mode) {
        return new CrossTable(cells, params, mode, true, true, null);
    }

    /** 处处一致的读法，只发布列合计（和总计），不发布行合计：PV-124 对“规格 × 壁厚”的做法搬到这张表上。 */
    static CrossTable resolveWithColumnTotalsOnly(CellContributions[][] cells, DisclosureParams params) {
        return new CrossTable(cells, params, Mode.CONSISTENT, false, true, null);
    }

    /**
     * 把联立检查用到这张表上的结果（处处一致的读法之上）。
     *
     * @param table       最后的表
     * @param shownBefore 只做逐条线的规则时单独显示的格子数
     * @param fellBack    退到了“格子都不显示，只出两个方向的合计”
     * @param clean       最后查不出问题。退到只出合计以后仍然可能查得出：那是合计之间的加减，隐藏格子修不了
     */
    record Repair(CrossTable table, int shownBefore, boolean fellBack, boolean clean) {
    }

    /**
     * 联立检查加修补：查出能加减出来而不满足门槛的合计，就在它涉及的行、列上，把数值最小的可见格子也隐藏，
     * 一个不够接着隐藏下一个最小的，直到这个合计加上新隐藏的格子满足门槛（PV-11 的办法）；重新做逐条线的规则，再查。
     * 挑不出格子或者查不完时，格子全部不显示。数值相同取行号小、列号小的，同样的输入结果相同。
     */
    static Repair repair(CellContributions[][] cells, DisclosureParams params, boolean zerosKnown, long nodeCap) {
        return repair(cells, params, zerosKnown, nodeCap, true);
    }

    /**
     * @param exhaustive 为真：把能加减出来的集合全部列一遍再判（小表上用）；为假：只找不够门槛的集合
     *                   （{@link LinearAudit.Analysis#findFailing}，大表上全部列一遍走不完）
     */
    static Repair repair(CellContributions[][] cells, DisclosureParams params, boolean zerosKnown, long nodeCap,
                         boolean exhaustive) {
        int rows = cells.length;
        int cols = cells[0].length;
        boolean[][] forced = new boolean[rows][cols];
        int shownBefore = -1;
        boolean fellBack = false;
        while (true) {
            CrossTable table = new CrossTable(cells, params, Mode.CONSISTENT, true, true, forced);
            if (shownBefore < 0) {
                shownBefore = table.shownCount();
            }
            LinearAudit.Report report = exhaustive ? table.audit(nodeCap, zerosKnown)
                    : LinearAudit.analyze(table.unknowns(), table.equations(zerosKnown))
                            .findFailing(params, List.of(), nodeCap);
            if (report.clean() || fellBack) {
                return new Repair(table, shownBefore, fellBack, report.clean());
            }
            int added = 0;
            if (!report.has(LinearAudit.Kind.NOT_FINISHED)) {
                for (LinearAudit.Finding finding : report.findings()) {
                    Set<Integer> rowsOfIssue = new HashSet<>();
                    Set<Integer> colsOfIssue = new HashSet<>();
                    List<CellContributions> sum = new ArrayList<>();
                    for (int unknown : finding.unknowns()) {
                        rowsOfIssue.add(unknown / cols);
                        colsOfIssue.add(unknown % cols);
                        sum.add(cells[unknown / cols][unknown % cols]);
                    }
                    while (LinearAudit.belowThreshold(CellContributions.combine(sum), params)) {
                        int best = -1;
                        for (int i = 0; i < rows; i++) {
                            for (int j = 0; j < cols; j++) {
                                if (!table.shown[i][j] || forced[i][j]
                                        || !(rowsOfIssue.contains(i) || colsOfIssue.contains(j))) {
                                    continue;
                                }
                                if (best < 0 || JointFixtures.total(cells[i][j])
                                        .compareTo(JointFixtures.total(cells[best / cols][best % cols])) < 0) {
                                    best = i * cols + j;
                                }
                            }
                        }
                        if (best < 0) {
                            break;
                        }
                        forced[best / cols][best % cols] = true;
                        sum.add(cells[best / cols][best % cols]);
                        added++;
                    }
                }
            }
            if (added == 0) {
                fellBack = true;
                for (boolean[] row : forced) {
                    java.util.Arrays.fill(row, true);
                }
            }
        }
    }

    /** 一条线上做第 9 步；合计不显示的线不做。把这条线上不单独显示的格子记进 into，有新增时返回 true。 */
    private boolean settle(int index, boolean isRow, boolean[][] forced, boolean[][] into) {
        if (!(isRow ? rowTotalShown[index] : colTotalShown[index])) {
            return false;
        }
        int length = isRow ? cols : rows;
        List<GroupMember> members = new ArrayList<>();
        Set<String> forcedKeys = new HashSet<>();
        for (int at = 0; at < length; at++) {
            int i = isRow ? index : at;
            int j = isRow ? at : index;
            members.add(new GroupMember("m" + at, at, cells[i][j]));
            if (forced[i][j]) {
                forcedKeys.add("m" + at);
            }
        }
        GroupOutcome outcome = SiblingGroup.resolveSupplementary(members, null, forcedKeys, params);
        Set<String> standalone = new HashSet<>(outcome.standalone());
        boolean changed = false;
        for (int at = 0; at < length; at++) {
            int i = isRow ? index : at;
            int j = isRow ? at : index;
            if (!standalone.contains("m" + at) && !into[i][j]) {
                into[i][j] = true;
                changed = true;
            }
        }
        return changed;
    }

    boolean isShown(int row, int col) {
        return shown[row][col];
    }

    boolean rowTotalShown(int row) {
        return rowTotalShown[row];
    }

    boolean colTotalShown(int col) {
        return colTotalShown[col];
    }

    CellContributions rowTotal(int row) {
        return JointFixtures.sum(line(row, true));
    }

    CellContributions colTotal(int col) {
        return JointFixtures.sum(line(col, false));
    }

    int shownCount() {
        int count = 0;
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                count += shown[i][j] ? 1 : 0;
            }
        }
        return count;
    }

    /** 未知数的下标：第 row 行第 col 列是 row × 列数 + col。 */
    int unknown(int row, int col) {
        return row * cols + col;
    }

    /**
     * 把发布的数放在一起做联立检查。
     *
     * @param zerosKnown 为真：假定厂家知道哪些格子没有数据（从严）；为假：没有数据的格子也是未知数
     */
    LinearAudit.Report audit(long nodeCap, boolean zerosKnown) {
        return LinearAudit.analyze(unknowns(), equations(zerosKnown)).enumerate(params, List.of(), nodeCap, false);
    }

    /** 全部未知数（每个格子一个），下标见 {@link #unknown}。 */
    List<CellContributions> unknowns() {
        List<CellContributions> unknowns = new ArrayList<>();
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                unknowns.add(cells[i][j]);
            }
        }
        return unknowns;
    }

    /** 这张表发布的数各是哪些未知数之和：可见的格子、可见的行合计、可见的列合计、总计。别的发布的数（销售大区）由调用方接在后面。 */
    List<int[]> equations(boolean zerosKnown) {
        List<int[]> equations = new ArrayList<>();
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                if (shown[i][j]) {
                    equations.add(new int[] {unknown(i, j)});
                }
            }
        }
        List<Integer> everything = new ArrayList<>();
        for (int i = 0; i < rows; i++) {
            List<Integer> own = new ArrayList<>();
            for (int j = 0; j < cols; j++) {
                if (!zerosKnown || !cells[i][j].hasNoData()) {
                    own.add(unknown(i, j));
                }
            }
            everything.addAll(own);
            if (rowTotalShown[i] && !own.isEmpty()) {
                equations.add(toArray(own));
            }
        }
        for (int j = 0; j < cols; j++) {
            List<Integer> own = new ArrayList<>();
            for (int i = 0; i < rows; i++) {
                if (!zerosKnown || !cells[i][j].hasNoData()) {
                    own.add(unknown(i, j));
                }
            }
            if (colTotalShown[j] && !own.isEmpty()) {
                equations.add(toArray(own));
            }
        }
        if (grandShown && !everything.isEmpty()) {
            equations.add(toArray(everything));
        }
        return equations;
    }

    CellContributions cell(int row, int col) {
        return cells[row][col];
    }

    /** 把表和查出的问题写成文字（只在试算结果里用，带企业数，不是给厂家看的东西）。 */
    String describe(LinearAudit.Report report) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                com.sdp.disclosure.CellStats stats = com.sdp.disclosure.DisclosureKernel.aggregate(cells[i][j]);
                text.append(shown[i][j] ? "  显示 " : "  隐藏 ").append(stats.contributorCount()).append("家/")
                        .append(stats.total().toPlainString());
            }
            text.append(rowTotalShown[i] ? "  | 行合计显示" : "  | 行合计隐藏").append('\n');
        }
        text.append("  列合计：");
        for (int j = 0; j < cols; j++) {
            text.append(colTotalShown[j] ? "显示 " : "隐藏 ");
        }
        text.append(grandShown ? "；总计显示\n" : "；总计隐藏\n");
        for (LinearAudit.Finding finding : report.findings()) {
            text.append("  能算出：");
            List<CellContributions> parts = new ArrayList<>();
            for (int unknown : finding.unknowns()) {
                text.append("(行").append(unknown / cols + 1).append(",列").append(unknown % cols + 1).append(")");
                parts.add(cells[unknown / cols][unknown % cols]);
            }
            com.sdp.disclosure.CellStats sum = com.sdp.disclosure.DisclosureKernel
                    .aggregate(CellContributions.combine(parts));
            text.append(" 之和 = ").append(sum.total().toPlainString()).append("，").append(sum.contributorCount())
                    .append(" 家企业，不够门槛\n");
        }
        return text.toString();
    }

    private List<CellContributions> line(int index, boolean isRow) {
        List<CellContributions> line = new ArrayList<>();
        for (int at = 0; at < (isRow ? cols : rows); at++) {
            line.add(isRow ? cells[index][at] : cells[at][index]);
        }
        return line;
    }

    private boolean passes(CellContributions cell) {
        return !cell.hasNoData() && !LinearAudit.belowThreshold(cell, params);
    }

    private static boolean[][] copy(boolean[][] source) {
        boolean[][] copy = new boolean[source.length][];
        for (int i = 0; i < source.length; i++) {
            copy[i] = source[i].clone();
        }
        return copy;
    }

    static int[] toArray(List<Integer> values) {
        int[] array = new int[values.size()];
        for (int i = 0; i < array.length; i++) {
            array[i] = values.get(i);
        }
        return array;
    }
}
