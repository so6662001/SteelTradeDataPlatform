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
    private final boolean[] rowTotalShown;
    private final boolean[] colTotalShown;
    private final boolean grandShown;
    private final DisclosureParams params;

    private CrossTable(CellContributions[][] cells, DisclosureParams params, Mode mode) {
        this.cells = cells;
        this.params = params;
        this.rows = cells.length;
        this.cols = cells[0].length;
        this.rowTotalShown = new boolean[rows];
        this.colTotalShown = new boolean[cols];
        List<CellContributions> all = new ArrayList<>();
        for (int i = 0; i < rows; i++) {
            rowTotalShown[i] = passes(JointFixtures.sum(line(i, true)));
            all.addAll(line(i, true));
        }
        for (int j = 0; j < cols; j++) {
            colTotalShown[j] = passes(JointFixtures.sum(line(j, false)));
        }
        this.grandShown = passes(JointFixtures.sum(all));
        boolean[][] hidden = new boolean[rows][cols];
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                hidden[i][j] = !passes(cells[i][j]);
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

    static CrossTable resolve(CellContributions[][] cells, DisclosureParams params, Mode mode) {
        return new CrossTable(cells, params, mode);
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

    /** 未知数的下标：第 row 行第 col 列是 row × 列数 + col。没有数据的格子当作已知是零（从严）。 */
    int unknown(int row, int col) {
        return row * cols + col;
    }

    /** 把发布的数放在一起做联立检查。 */
    LinearAudit.Report audit(long nodeCap) {
        List<CellContributions> unknowns = new ArrayList<>();
        List<int[]> equations = new ArrayList<>();
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                unknowns.add(cells[i][j]);
                if (shown[i][j] && !cells[i][j].hasNoData()) {
                    equations.add(new int[] {unknown(i, j)});
                }
            }
        }
        List<Integer> everything = new ArrayList<>();
        for (int i = 0; i < rows; i++) {
            List<Integer> own = new ArrayList<>();
            for (int j = 0; j < cols; j++) {
                if (!cells[i][j].hasNoData()) {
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
                if (!cells[i][j].hasNoData()) {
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
        return LinearAudit.analyze(unknowns, equations).enumerate(params, List.of(), nodeCap, false);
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
