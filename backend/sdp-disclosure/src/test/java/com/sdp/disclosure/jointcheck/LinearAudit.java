package com.sdp.disclosure.jointcheck;

import com.sdp.disclosure.CellContributions;
import com.sdp.disclosure.DisclosureKernel;
import com.sdp.disclosure.DisclosureParams;
import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 联立检查的原型（T-M4-19 的试算用，不是正式实现）：给一组未知数和一组发布出来的等式，找出“能用发布的数加减出来”的
 * 未知数集合，看它们的合计够不够门槛。
 *
 * <p>模型：每个未知数是一个没有单独发布的最小数据块，带着企业一级的贡献；每条等式是“发布的一个数 = 若干未知数之和”，
 * 系数只有 0 和 1。一个集合“能加减出来”，严格的说法是它的指示向量落在等式系数矩阵的行空间里：存在一组有理数系数，
 * 把发布的数按这组系数加减，各未知数的系数恰好是“集合里的 1、集合外的 0”。等价地，指示向量和零空间的每个向量正交。
 *
 * <p>算法：
 * <ol>
 *   <li>出现在完全相同的等式里的未知数合成一类（它们永远一起出现，分不开）；不在任何等式里的未知数算不出来，丢掉；</li>
 *   <li>只剩一个未知类的等式直接解出这一类，从别的等式里消去，反复做；</li>
 *   <li>剩下的按“有没有共同的等式”分成互不相关的块，每一块用精确的有理数做行化简，得到零空间的一组基；</li>
 *   <li>每一块里搜索能加减出来的集合：从一个类出发，哪个零空间向量上的和不是零，就从这个向量里再挑一个类加进来，
 *       直到全部为零。每一个“最小的能加减出来的集合”都会被搜到；搜到的每个集合都是真的能加减出来的。</li>
 * </ol>
 *
 * <p>为什么只查最小的：贡献都不是负数时，两个不相交、各自够门槛的集合并起来仍然够门槛（企业数只多不少，
 * 每家的占比不超过两边占比里大的那个），而任何能加减出来的集合都是若干个最小集合的不相交并。
 * 有负数（退货多于销售的格子）时这条不成立，这里没有处理。
 *
 * <p>搜索的节点数有上限，超过算“查不完”，调用方按不通过处理；上限是节点数不是时间，所以同样的输入结果相同。
 */
final class LinearAudit {

    /** 只给试算看哪里慢用：两种搜索各走了多少节点，各找到多少个能加减出来的集合。 */
    static long fewNodes;
    static long dominatedNodes;
    static long fewSets;
    static long dominatedSets;

    /**
     * 只给耗时试算用：不是 0 时，行化简和搜索做到这个时刻（{@link System#nanoTime()}）还没有完就抛
     * {@link JointCheck.OverBudget}，这张表记“没有算完”。正式实现不能按时间截断，只能用节点数。
     */
    static long deadlineNanos;

    private static void checkDeadline() {
        if (deadlineNanos != 0 && System.nanoTime() > deadlineNanos) {
            throw new JointCheck.OverBudget("超过了试算的时间上限");
        }
    }

    private LinearAudit() {
    }

    /** 行化简时数太大或者块太大，算不了。调用方按不通过处理。 */
    static final class TooHard extends RuntimeException {
        private static final long serialVersionUID = 1L;

        TooHard(String message) {
            super(message);
        }
    }

    /** 一处问题的种类。 */
    enum Kind {
        /** 能加减出来的一个合计，有数据但不够门槛。 */
        BELOW_THRESHOLD,
        /** 一个要保护的格子能被唯一算出来。 */
        CELL_COMPUTABLE,
        /** 这一块搜索超过了节点数上限，没查完。 */
        NOT_FINISHED
    }

    /**
     * 一处问题。
     *
     * @param kind     哪一种
     * @param unknowns 涉及的未知数下标，升序
     */
    record Finding(Kind kind, int[] unknowns) {

        @Override
        public String toString() {
            return kind + Arrays.toString(unknowns);
        }
    }

    /**
     * 一次检查的结果。
     *
     * @param findings 查出的问题，顺序固定
     * @param nodes    搜索走过的节点数
     * @param sets     搜到的能加减出来的集合个数（含直接解出的类）
     * @param leaves   {@code collectAll} 为真时，搜到的全部集合（未知数下标）；否则为空
     */
    record Report(List<Finding> findings, long nodes, long sets, List<int[]> leaves) {

        boolean clean() {
            return findings.isEmpty();
        }

        boolean has(Kind kind) {
            for (Finding finding : findings) {
                if (finding.kind() == kind) {
                    return true;
                }
            }
            return false;
        }
    }

    static Analysis analyze(List<CellContributions> unknowns, List<int[]> rows) {
        return new Analysis(unknowns, rows);
    }

    /** 行化简以后的等式组，可以反复问“这个集合能不能加减出来”。 */
    static final class Analysis {

        /** 一块里的类和等式太多时不做行化简（稠密矩阵放不下）。 */
        private static final long MAX_MATRIX_ENTRIES = 6_000_000L;

        private final List<CellContributions> unknowns;
        private final int[] classOf;
        private final List<int[]> classMembers = new ArrayList<>();
        private final CellContributions[] classData;
        private final boolean[] known;
        private final int[] componentOf;
        private final int[] localIndex;
        private final List<Component> components = new ArrayList<>();

        private Analysis(List<CellContributions> unknowns, List<int[]> rows) {
            this.unknowns = unknowns;
            int n = unknowns.size();
            // 1. 同样的等式里出现的未知数合成一类
            List<List<Integer>> rowsOfUnknown = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                rowsOfUnknown.add(new ArrayList<>(4));
            }
            for (int r = 0; r < rows.size(); r++) {
                for (int unknown : rows.get(r)) {
                    List<Integer> own = rowsOfUnknown.get(unknown);
                    if (!own.isEmpty() && own.get(own.size() - 1) == r) {
                        throw new IllegalArgumentException("同一条等式里一个未知数只能出现一次");
                    }
                    own.add(r);
                }
            }
            classOf = new int[n];
            Map<List<Integer>, Integer> classBySignature = new HashMap<>();
            List<List<Integer>> membersOfClass = new ArrayList<>();
            List<List<Integer>> rowsOfClass = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                List<Integer> signature = rowsOfUnknown.get(i);
                if (signature.isEmpty()) {
                    classOf[i] = -1;
                    continue;
                }
                Integer id = classBySignature.get(signature);
                if (id == null) {
                    id = membersOfClass.size();
                    classBySignature.put(signature, id);
                    membersOfClass.add(new ArrayList<>());
                    rowsOfClass.add(signature);
                }
                classOf[i] = id;
                membersOfClass.get(id).add(i);
            }
            int classCount = membersOfClass.size();
            classData = new CellContributions[classCount];
            for (int c = 0; c < classCount; c++) {
                List<Integer> members = membersOfClass.get(c);
                int[] ids = new int[members.size()];
                List<CellContributions> cells = new ArrayList<>(ids.length);
                for (int i = 0; i < ids.length; i++) {
                    ids[i] = members.get(i);
                    cells.add(unknowns.get(ids[i]));
                }
                classMembers.add(ids);
                classData[c] = cells.size() == 1 ? cells.get(0) : CellContributions.combine(cells);
            }

            // 2. 等式改写成类的集合；只剩一个类的等式直接解出这一类
            int rowCount = rows.size();
            int[] remaining = new int[rowCount];
            List<List<Integer>> classesOfRow = new ArrayList<>(rowCount);
            for (int r = 0; r < rowCount; r++) {
                classesOfRow.add(new ArrayList<>());
            }
            for (int c = 0; c < classCount; c++) {
                for (int r : rowsOfClass.get(c)) {
                    classesOfRow.get(r).add(c);
                    remaining[r]++;
                }
            }
            known = new boolean[classCount];
            Deque<Integer> single = new ArrayDeque<>();
            for (int r = 0; r < rowCount; r++) {
                if (remaining[r] == 1) {
                    single.add(r);
                }
            }
            while (!single.isEmpty()) {
                int r = single.poll();
                if (remaining[r] != 1) {
                    continue;
                }
                int solved = -1;
                for (int c : classesOfRow.get(r)) {
                    if (!known[c]) {
                        solved = c;
                        break;
                    }
                }
                known[solved] = true;
                for (int other : rowsOfClass.get(solved)) {
                    if (--remaining[other] == 1) {
                        single.add(other);
                    }
                }
            }

            // 3. 剩下的类按共同的等式分块
            int[] parent = new int[classCount];
            for (int c = 0; c < classCount; c++) {
                parent[c] = c;
            }
            List<int[]> liveRows = new ArrayList<>();
            Map<List<Integer>, Boolean> seenRows = new HashMap<>();
            for (int r = 0; r < rowCount; r++) {
                if (remaining[r] < 2) {
                    continue;
                }
                List<Integer> live = new ArrayList<>(remaining[r]);
                for (int c : classesOfRow.get(r)) {
                    if (!known[c]) {
                        live.add(c);
                    }
                }
                if (seenRows.put(live, Boolean.TRUE) != null) {
                    continue;
                }
                int[] ids = new int[live.size()];
                for (int i = 0; i < ids.length; i++) {
                    ids[i] = live.get(i);
                    union(parent, ids[0], ids[i]);
                }
                liveRows.add(ids);
            }
            componentOf = new int[classCount];
            localIndex = new int[classCount];
            Arrays.fill(componentOf, -1);
            Map<Integer, Integer> componentByRoot = new LinkedHashMap<>();
            List<List<Integer>> classesOfComponent = new ArrayList<>();
            for (int c = 0; c < classCount; c++) {
                if (known[c]) {
                    continue;
                }
                int root = find(parent, c);
                Integer id = componentByRoot.get(root);
                if (id == null) {
                    id = classesOfComponent.size();
                    componentByRoot.put(root, id);
                    classesOfComponent.add(new ArrayList<>());
                }
                componentOf[c] = id;
                localIndex[c] = classesOfComponent.get(id).size();
                classesOfComponent.get(id).add(c);
            }
            List<List<int[]>> rowsOfComponent = new ArrayList<>();
            for (int i = 0; i < classesOfComponent.size(); i++) {
                rowsOfComponent.add(new ArrayList<>());
            }
            for (int[] row : liveRows) {
                rowsOfComponent.get(componentOf[row[0]]).add(row);
            }
            for (int i = 0; i < classesOfComponent.size(); i++) {
                components.add(reduce(classesOfComponent.get(i), rowsOfComponent.get(i)));
            }
        }

        private Component reduce(List<Integer> classes, List<int[]> rows) {
            int n = classes.size();
            int m = rows.size();
            if ((long) n * m > MAX_MATRIX_ENTRIES) {
                throw new TooHard("一块里有 " + n + " 个类、" + m + " 条等式，超过原型能做的规模");
            }
            Frac[][] a = new Frac[m][n];
            for (int r = 0; r < m; r++) {
                Arrays.fill(a[r], Frac.ZERO);
                for (int c : rows.get(r)) {
                    a[r][localIndex[c]] = Frac.ONE;
                }
            }
            int[] pivotColumn = new int[Math.min(m, n)];
            boolean[] isPivot = new boolean[n];
            int rank = 0;
            List<int[]> vectorIndex = new ArrayList<>();
            List<long[]> vectorCoefficient = new ArrayList<>();
            try {
                for (int col = 0; col < n && rank < m; col++) {
                    checkDeadline();
                    int found = -1;
                    for (int r = rank; r < m; r++) {
                        if (!a[r][col].isZero()) {
                            found = r;
                            break;
                        }
                    }
                    if (found < 0) {
                        continue;
                    }
                    Frac[] pivotRow = a[found];
                    a[found] = a[rank];
                    a[rank] = pivotRow;
                    Frac lead = pivotRow[col];
                    if (!lead.isOne()) {
                        for (int c = col; c < n; c++) {
                            if (!pivotRow[c].isZero()) {
                                pivotRow[c] = pivotRow[c].dividedBy(lead);
                            }
                        }
                    }
                    for (int r = 0; r < m; r++) {
                        if (r == rank || a[r][col].isZero()) {
                            continue;
                        }
                        Frac factor = a[r][col];
                        Frac[] row = a[r];
                        for (int c = col; c < n; c++) {
                            if (!pivotRow[c].isZero()) {
                                row[c] = row[c].minus(factor.times(pivotRow[c]));
                            }
                        }
                    }
                    pivotColumn[rank] = col;
                    isPivot[col] = true;
                    rank++;
                }
                // 零空间的基：每个不是主元的列一个向量，乘上分母的最小公倍数变成整数
                for (int free = 0; free < n; free++) {
                    if (isPivot[free]) {
                        continue;
                    }
                    long scale = 1;
                    int size = 1;
                    for (int i = 0; i < rank; i++) {
                        Frac value = a[i][free];
                        if (!value.isZero()) {
                            size++;
                            scale = lcm(scale, value.den());
                        }
                    }
                    int[] index = new int[size];
                    long[] coefficient = new long[size];
                    int at = 0;
                    for (int i = 0; i < rank; i++) {
                        Frac value = a[i][free];
                        if (!value.isZero()) {
                            index[at] = pivotColumn[i];
                            coefficient[at] = Math.negateExact(Math.multiplyExact(value.num(), scale / value.den()));
                            at++;
                        }
                    }
                    index[at] = free;
                    coefficient[at] = scale;
                    vectorIndex.add(index);
                    vectorCoefficient.add(coefficient);
                }
            } catch (ArithmeticException overflow) {
                throw new TooHard("行化简时数超出了 long 的范围");
            }
            return new Component(classes, vectorIndex, vectorCoefficient);
        }

        int componentCount() {
            return components.size();
        }

        /** 最大的一块里有多少个类。 */
        int largestComponent() {
            int largest = 0;
            for (Component component : components) {
                largest = Math.max(largest, component.size);
            }
            return largest;
        }

        /** 这一组未知数的合计能不能用发布的数加减出来。空集合不算。 */
        boolean isDeterminable(int[] set) {
            if (set.length == 0) {
                return false;
            }
            Map<Integer, Integer> covered = new HashMap<>();
            for (int unknown : set) {
                int c = classOf[unknown];
                if (c < 0) {
                    return false;
                }
                covered.merge(c, 1, Integer::sum);
            }
            Map<Long, Long> sums = new HashMap<>();
            for (Map.Entry<Integer, Integer> entry : covered.entrySet()) {
                int c = entry.getKey();
                if (entry.getValue() != classMembers.get(c).length) {
                    // 一类未知数分不开，只取其中一部分算不出来
                    return false;
                }
                if (known[c]) {
                    continue;
                }
                Component component = components.get(componentOf[c]);
                int local = localIndex[c];
                int[] vectors = component.vectorsOfClass[local];
                long[] coefficients = component.coefficientsOfClass[local];
                for (int i = 0; i < vectors.length; i++) {
                    sums.merge(((long) componentOf[c] << 32) | vectors[i], coefficients[i], Long::sum);
                }
            }
            for (long sum : sums.values()) {
                if (sum != 0) {
                    return false;
                }
            }
            return true;
        }

        /**
         * 找出能加减出来、有数据但不够门槛的合计，以及能被唯一算出来的要保护的格子。
         *
         * @param protectedSets 要保护的格子，每个是一组未知数下标；可以为空
         * @param nodeCap       每一块搜索的节点数上限
         * @param collectAll    为真时把搜到的全部集合都带回来（只在小规模的对照测试里用）
         */
        Report enumerate(DisclosureParams params, List<int[]> protectedSets, long nodeCap, boolean collectAll) {
            List<Finding> findings = new ArrayList<>();
            List<int[]> leaves = new ArrayList<>();
            long nodes = 0;
            long sets = 0;
            for (int c = 0; c < classMembers.size(); c++) {
                if (!known[c]) {
                    continue;
                }
                sets++;
                if (collectAll) {
                    leaves.add(classMembers.get(c).clone());
                }
                if (belowThreshold(classData[c], params)) {
                    findings.add(new Finding(Kind.BELOW_THRESHOLD, classMembers.get(c).clone()));
                }
            }
            for (Component component : components) {
                Search search = new Search(component, params, nodeCap, collectAll);
                List<Integer> roots = new ArrayList<>(component.size);
                for (int local = 0; local < component.size; local++) {
                    roots.add(local);
                }
                boolean finished = search.run(roots);
                nodes += search.nodes;
                sets += search.sets;
                findings.addAll(search.findings);
                leaves.addAll(search.leaves);
                if (!finished) {
                    findings.add(new Finding(Kind.NOT_FINISHED, unknownsOf(component.classes)));
                }
            }
            for (int[] cell : protectedSets) {
                if (isDeterminable(cell)) {
                    int[] sorted = cell.clone();
                    Arrays.sort(sorted);
                    findings.add(new Finding(Kind.CELL_COMPUTABLE, sorted));
                }
            }
            return new Report(findings, nodes, sets, leaves);
        }

        /**
         * 和 {@link #enumerate} 查的是同一件事，但只找“不够门槛”的集合，不把能加减出来的集合全部列一遍。
         * 大表上全部列一遍走不完；不够门槛的集合有两种，各用一个上界把搜索剪短：
         * <ul>
         *   <li>企业数不到 k 的：集合里每一类的企业数都不到 k，合起来也不到 k。搜索时企业数一到 k 就不再往下；</li>
         *   <li>企业数够、优势度不过的：占比最大的那一家 e，在集合里的占比一定大于 min(优势度 1, 优势度 2 的一半)。
         *       对每一家可能的 e，把“e 的量 − 按这个比例折算的全部量”记成一个余量，余量加上还能加进来的正的部分
         *       不大于零时，这一支再怎么加也不会不过，剪掉。</li>
         * </ul>
         * 两条都是必要条件，剪掉的分支里没有不够门槛的最小集合；搜到的集合最后都用真正的判定再判一次。
         * 要求贡献都不是负数，而且各未知数的企业明细都记在 {@link Ledger} 里。
         */
        Report findFailing(DisclosureParams params, List<int[]> protectedSets, long nodeCap) {
            List<Finding> findings = new ArrayList<>();
            long nodes = 0;
            long sets = 0;
            for (int c = 0; c < classMembers.size(); c++) {
                if (known[c] && belowThreshold(classData[c], params)) {
                    sets++;
                    findings.add(new Finding(Kind.BELOW_THRESHOLD, classMembers.get(c).clone()));
                }
            }
            for (Component component : components) {
                List<Map<Long, BigDecimal>> detail = new ArrayList<>(component.size);
                BigDecimal[] total = new BigDecimal[component.size];
                for (int local = 0; local < component.size; local++) {
                    Map<Long, BigDecimal> own = new TreeMap<>();
                    for (int unknown : classMembers.get(component.classes.get(local))) {
                        for (Map.Entry<Long, BigDecimal> entry : Ledger.detail(unknowns.get(unknown)).entrySet()) {
                            if (entry.getValue().signum() < 0) {
                                throw new TooHard("有负数的贡献，这个办法不适用");
                            }
                            own.merge(entry.getKey(), entry.getValue(), BigDecimal::add);
                        }
                    }
                    detail.add(own);
                    BigDecimal sum = BigDecimal.ZERO;
                    for (BigDecimal amount : own.values()) {
                        sum = sum.add(amount);
                    }
                    total[local] = sum;
                }
                Set<List<Integer>> seen = new HashSet<>();
                long used = 0;
                boolean finished = true;
                List<Finding> own = new ArrayList<>();

                // 企业数不到 k 的
                int few = params.k() - 1;
                List<Integer> smallRoots = new ArrayList<>();
                for (int local = 0; local < component.size; local++) {
                    if (detail.get(local).size() <= few) {
                        smallRoots.add(local);
                    }
                }
                if (!smallRoots.isEmpty()) {
                    Search search = new Search(component, params, nodeCap - used, false);
                    search.seen = seen;
                    search.detail = detail;
                    search.maxEnterprises = few;
                    finished = search.run(smallRoots);
                    fewNodes += search.nodes;
                    fewSets += search.sets;
                    used += search.nodes;
                    sets += search.sets;
                    own.addAll(search.findings);
                }

                // 优势度不过的：按占比最大的那一家分别搜
                BigDecimal share = BigDecimal.valueOf(Math.min(2L * params.dominance1Percent(),
                        params.dominance2Percent()));
                BigDecimal twoHundred = BigDecimal.valueOf(200);
                Map<Long, List<Integer>> rootsOfEnterprise = new TreeMap<>();
                for (int local = 0; local < component.size; local++) {
                    for (Map.Entry<Long, BigDecimal> entry : detail.get(local).entrySet()) {
                        if (entry.getValue().multiply(twoHundred).compareTo(total[local].multiply(share)) > 0) {
                            rootsOfEnterprise.computeIfAbsent(entry.getKey(), key -> new ArrayList<>()).add(local);
                        }
                    }
                }
                for (Map.Entry<Long, List<Integer>> entry : rootsOfEnterprise.entrySet()) {
                    if (!finished) {
                        break;
                    }
                    BigDecimal[] gain = new BigDecimal[component.size];
                    for (int local = 0; local < component.size; local++) {
                        BigDecimal mine = detail.get(local).getOrDefault(entry.getKey(), BigDecimal.ZERO);
                        gain[local] = mine.multiply(twoHundred).subtract(total[local].multiply(share));
                    }
                    Search search = new Search(component, params, nodeCap - used, false);
                    search.seen = seen;
                    search.gain = gain;
                    search.positives = entry.getValue();
                    finished = search.run(entry.getValue());
                    dominatedNodes += search.nodes;
                    dominatedSets += search.sets;
                    used += search.nodes;
                    sets += search.sets;
                    own.addAll(search.findings);
                }
                nodes += used;
                findings.addAll(own);
                if (!finished) {
                    findings.add(new Finding(Kind.NOT_FINISHED, unknownsOf(component.classes)));
                }
            }
            for (int[] cell : protectedSets) {
                if (isDeterminable(cell)) {
                    int[] sorted = cell.clone();
                    Arrays.sort(sorted);
                    findings.add(new Finding(Kind.CELL_COMPUTABLE, sorted));
                }
            }
            return new Report(findings, nodes, sets, List.of());
        }

        private int[] unknownsOf(List<Integer> classes) {
            int size = 0;
            for (int c : classes) {
                size += classMembers.get(c).length;
            }
            int[] all = new int[size];
            int at = 0;
            for (int c : classes) {
                for (int unknown : classMembers.get(c)) {
                    all[at++] = unknown;
                }
            }
            Arrays.sort(all);
            return all;
        }

        /** 一组未知数合起来的贡献。 */
        CellContributions sumOf(int[] set) {
            List<CellContributions> cells = new ArrayList<>(set.length);
            for (int unknown : set) {
                cells.add(unknowns.get(unknown));
            }
            return CellContributions.combine(cells);
        }

        private final class Search {
            private final Component component;
            private final DisclosureParams params;
            private final long nodeCap;
            private final boolean collectAll;
            private final boolean[] inSet;
            private final boolean[] excluded;
            private final long[] sums;
            private final List<Integer> chosen = new ArrayList<>();
            private final List<Finding> findings = new ArrayList<>();
            private final List<int[]> leaves = new ArrayList<>();
            private long nodes;
            private long sets;
            /** 不为空时：同一个集合只报一次（几次搜索共用）。 */
            private Set<List<Integer>> seen;
            /** 不为空时：只找企业数不超过 maxEnterprises 的集合；各类的企业明细。 */
            private List<Map<Long, BigDecimal>> detail;
            private int maxEnterprises;
            private final Map<Long, Integer> present = new HashMap<>();
            /** 不为空时：只找余量可能为正的集合；各类的余量，和余量为正的那些类。 */
            private BigDecimal[] gain;
            private List<Integer> positives;
            private BigDecimal margin = BigDecimal.ZERO;

            Search(Component component, DisclosureParams params, long nodeCap, boolean collectAll) {
                this.component = component;
                this.params = params;
                this.nodeCap = nodeCap;
                this.collectAll = collectAll;
                this.inSet = new boolean[component.size];
                this.excluded = new boolean[component.size];
                this.sums = new long[component.vectorIndex.size()];
            }

            /** 从给定的各个类出发搜。搜完返回 true；超过节点数上限返回 false。 */
            boolean run(List<Integer> roots) {
                for (int root : roots) {
                    add(root);
                    boolean finished = extend();
                    remove(root);
                    // 以后的集合都不含这个类：含它的已经搜完了
                    excluded[root] = true;
                    if (!finished) {
                        return false;
                    }
                }
                return true;
            }

            private boolean extend() {
                if (++nodes > nodeCap) {
                    return false;
                }
                if ((nodes & 0xFFF) == 0) {
                    checkDeadline();
                }
                if (gain != null) {
                    BigDecimal reachable = margin;
                    for (int local : positives) {
                        if (!inSet[local] && !excluded[local]) {
                            reachable = reachable.add(gain[local]);
                        }
                    }
                    if (reachable.signum() <= 0) {
                        // 再怎么加，这一家的占比也到不了会不过的程度
                        return true;
                    }
                }
                int best = -1;
                int bestCount = Integer.MAX_VALUE;
                for (int v = 0; v < sums.length; v++) {
                    if (sums[v] == 0) {
                        continue;
                    }
                    int count = 0;
                    int[] index = component.vectorIndex.get(v);
                    long[] coefficient = component.vectorCoefficient.get(v);
                    for (int i = 0; i < index.length; i++) {
                        if (usable(index[i], coefficient[i], sums[v])) {
                            count++;
                        }
                    }
                    if (count == 0) {
                        // 这个向量上的和再也消不掉，这一支走不通
                        return true;
                    }
                    if (count < bestCount) {
                        bestCount = count;
                        best = v;
                    }
                }
                if (best < 0) {
                    leaf();
                    return true;
                }
                int[] index = component.vectorIndex.get(best);
                long[] coefficient = component.vectorCoefficient.get(best);
                long sum = sums[best];
                int[] candidates = new int[bestCount];
                int at = 0;
                for (int i = 0; i < index.length; i++) {
                    if (usable(index[i], coefficient[i], sum)) {
                        candidates[at++] = index[i];
                    }
                }
                boolean finished = true;
                int tried = 0;
                for (; tried < candidates.length && finished; tried++) {
                    int candidate = candidates[tried];
                    add(candidate);
                    finished = extend();
                    remove(candidate);
                    // 后面几支不再含它，免得同一个集合搜到两次
                    excluded[candidate] = true;
                }
                for (int i = 0; i < tried; i++) {
                    excluded[candidates[i]] = false;
                }
                return finished;
            }

            /** 一个类能不能用来把这个向量上的和往零拉：不在集合里、没被排除、系数和现在的和异号。 */
            private boolean usable(int local, long coefficient, long sum) {
                return !inSet[local] && !excluded[local] && (coefficient > 0) != (sum > 0) && fits(local);
            }

            /** 只找企业数少的集合时：加进这一类以后企业数还在上限以内。 */
            private boolean fits(int local) {
                if (detail == null) {
                    return true;
                }
                Map<Long, BigDecimal> own = detail.get(local);
                if (own.size() > maxEnterprises) {
                    return false;
                }
                int count = present.size();
                for (Long enterprise : own.keySet()) {
                    if (!present.containsKey(enterprise) && ++count > maxEnterprises) {
                        return false;
                    }
                }
                return true;
            }

            private void add(int local) {
                inSet[local] = true;
                chosen.add(local);
                adjust(local, 1);
                if (detail != null) {
                    for (Long enterprise : detail.get(local).keySet()) {
                        present.merge(enterprise, 1, Integer::sum);
                    }
                }
                if (gain != null) {
                    margin = margin.add(gain[local]);
                }
            }

            private void remove(int local) {
                inSet[local] = false;
                chosen.remove(chosen.size() - 1);
                adjust(local, -1);
                if (detail != null) {
                    for (Long enterprise : detail.get(local).keySet()) {
                        if (present.merge(enterprise, -1, Integer::sum) == 0) {
                            present.remove(enterprise);
                        }
                    }
                }
                if (gain != null) {
                    margin = margin.subtract(gain[local]);
                }
            }

            private void adjust(int local, int sign) {
                int[] vectors = component.vectorsOfClass[local];
                long[] coefficients = component.coefficientsOfClass[local];
                for (int i = 0; i < vectors.length; i++) {
                    sums[vectors[i]] += sign * coefficients[i];
                }
            }

            private void leaf() {
                if (seen != null) {
                    List<Integer> key = new ArrayList<>(chosen);
                    key.sort(null);
                    if (!seen.add(key)) {
                        return;
                    }
                }
                sets++;
                List<CellContributions> cells = new ArrayList<>(chosen.size());
                List<Integer> classes = new ArrayList<>(chosen.size());
                for (int local : chosen) {
                    int c = component.classes.get(local);
                    classes.add(c);
                    cells.add(classData[c]);
                }
                boolean bad = belowThreshold(CellContributions.combine(cells), params);
                if (bad || collectAll) {
                    int[] set = unknownsOf(classes);
                    if (collectAll) {
                        leaves.add(set);
                    }
                    if (bad) {
                        findings.add(new Finding(Kind.BELOW_THRESHOLD, set));
                    }
                }
            }
        }
    }

    /** 有数据而且不够门槛。没有数据的合计不算问题（和现有的逐对检查一致）。 */
    static boolean belowThreshold(CellContributions sum, DisclosureParams params) {
        return !sum.hasNoData() && !DisclosureKernel.judge(DisclosureKernel.aggregate(sum), params).disclosable();
    }

    private static final class Component {
        private final List<Integer> classes;
        private final int size;
        private final List<int[]> vectorIndex;
        private final List<long[]> vectorCoefficient;
        private final int[][] vectorsOfClass;
        private final long[][] coefficientsOfClass;

        Component(List<Integer> classes, List<int[]> vectorIndex, List<long[]> vectorCoefficient) {
            this.classes = classes;
            this.size = classes.size();
            this.vectorIndex = vectorIndex;
            this.vectorCoefficient = vectorCoefficient;
            int[] counts = new int[size];
            for (int[] index : vectorIndex) {
                for (int local : index) {
                    counts[local]++;
                }
            }
            vectorsOfClass = new int[size][];
            coefficientsOfClass = new long[size][];
            for (int local = 0; local < size; local++) {
                vectorsOfClass[local] = new int[counts[local]];
                coefficientsOfClass[local] = new long[counts[local]];
            }
            int[] at = new int[size];
            for (int v = 0; v < vectorIndex.size(); v++) {
                int[] index = vectorIndex.get(v);
                long[] coefficient = vectorCoefficient.get(v);
                for (int i = 0; i < index.length; i++) {
                    int local = index[i];
                    vectorsOfClass[local][at[local]] = v;
                    coefficientsOfClass[local][at[local]] = coefficient[i];
                    at[local]++;
                }
            }
        }
    }

    private static int find(int[] parent, int x) {
        int at = x;
        while (parent[at] != at) {
            parent[at] = parent[parent[at]];
            at = parent[at];
        }
        return at;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a);
        int rb = find(parent, b);
        if (ra != rb) {
            parent[Math.max(ra, rb)] = Math.min(ra, rb);
        }
    }

    private static long lcm(long a, long b) {
        long x = a;
        long y = b;
        while (y != 0) {
            long t = x % y;
            x = y;
            y = t;
        }
        return Math.multiplyExact(a / x, b);
    }
}
