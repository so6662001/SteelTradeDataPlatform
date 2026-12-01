package com.sdp.disclosure.rollup;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 地区的上下级关系：哪个地区的直接下级是哪些。不可变。由调用方从主数据（行政区划字典、自定义销售大区）读出来填。
 *
 * <p>PV-132 适用于每一对相邻的上下级：全国与省、省与地级市、自定义销售大区与它所含的省和市（推断 N-89）。
 * 一个地区可以有几个上级（一个省既在全国之下，又在某个销售大区之下）。全国、销售大区没有行政区划代码，
 * 由调用方给一个不和行政区划代码相撞的编码。
 *
 * <p>同一个上级的各个下级，数据不能互相重叠（不要把一个省和这个省的市同时列为一个大区的直接下级）：
 * 这里没法检查，重叠时“上级减去可见下级”就不是剩下那些下级的合计了。
 *
 * <p><b>一个地区有两个上级时要当心</b>：逐对检查只挡得住“一个上级减它自己的下级”，挡不住拿两套上下级的数一起减
 * （全国 − 销售大区 − 大区以外各可见省 = 大区以外那个被隐藏的省）。销售大区由整省组成时，把关系列成一棵树就没有这个问题：
 * 全国的直接下级是各销售大区和不属于任何大区的省，大区的直接下级是它的省，省的直接下级是市（{@link #isTree()} 为 true）。
 * 销售大区里有别的省的个别地级市时列不成树，这种情形逐对检查不保证安全，见 README“合并、上卷与补充屏蔽”一节。
 */
public final class RegionHierarchy {

    private static final RegionHierarchy NONE = new RegionHierarchy(new TreeMap<>(), List.of());

    private final Map<String, List<String>> childrenByParent;
    private final List<String> parentsTopDown;

    private RegionHierarchy(Map<String, List<String>> childrenByParent, List<String> parentsTopDown) {
        this.childrenByParent = childrenByParent;
        this.parentsTopDown = parentsTopDown;
    }

    /** 没有上下级关系：只有一个地区，或者各地区互不相干。 */
    public static RegionHierarchy none() {
        return NONE;
    }

    /**
     * @param childrenByParent 上级地区的编码 → 它的直接下级的编码
     * @throws IllegalArgumentException 有地区是自己的上级（直接或者绕一圈）
     */
    public static RegionHierarchy of(Map<String, ? extends Collection<String>> childrenByParent) {
        Objects.requireNonNull(childrenByParent, "上下级关系不能为空");
        Map<String, List<String>> children = new TreeMap<>();
        for (Map.Entry<String, ? extends Collection<String>> entry : childrenByParent.entrySet()) {
            String parent = requireCode(entry.getKey());
            Set<String> sorted = new TreeSet<>();
            for (String child : entry.getValue()) {
                sorted.add(requireCode(child));
            }
            if (!sorted.isEmpty()) {
                children.put(parent, List.copyOf(sorted));
            }
        }
        Map<String, Integer> depths = new HashMap<>();
        for (String parent : children.keySet()) {
            depth(parent, children, depths, new TreeSet<>());
        }
        List<String> parents = new ArrayList<>(children.keySet());
        // 先上后下：离最上面一级越近的越先处理；同一级按编码
        parents.sort(Comparator.comparing((String parent) -> depths.get(parent)).thenComparing(parent -> parent));
        return new RegionHierarchy(Collections.unmodifiableMap(children), List.copyOf(parents));
    }

    /** 有下级的地区，先上后下。 */
    public List<String> parentsTopDown() {
        return parentsTopDown;
    }

    /** 一个地区的直接下级，按编码从小到大；没有下级时为空。 */
    public List<String> children(String parent) {
        return childrenByParent.getOrDefault(parent, List.of());
    }

    /** 每个地区最多只有一个上级。 */
    public boolean isTree() {
        Set<String> seen = new TreeSet<>();
        for (List<String> children : childrenByParent.values()) {
            for (String child : children) {
                if (!seen.add(child)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** 一个地区在上下级关系里离最上面一级有多远：没有上级的是 0。 */
    private static int depth(String region, Map<String, List<String>> children, Map<String, Integer> depths,
                             Set<String> onPath) {
        Integer known = depths.get(region);
        if (known != null) {
            return known;
        }
        if (!onPath.add(region)) {
            throw new IllegalArgumentException("地区的上下级关系里有环：" + region);
        }
        int depth = 0;
        for (Map.Entry<String, List<String>> entry : children.entrySet()) {
            if (entry.getValue().contains(region)) {
                depth = Math.max(depth, depth(entry.getKey(), children, depths, onPath) + 1);
            }
        }
        onPath.remove(region);
        depths.put(region, depth);
        return depth;
    }

    private static String requireCode(String code) {
        Objects.requireNonNull(code, "地区的编码不能为空");
        if (code.isBlank()) {
            throw new IllegalArgumentException("地区的编码不能是空白");
        }
        return code;
    }
}
