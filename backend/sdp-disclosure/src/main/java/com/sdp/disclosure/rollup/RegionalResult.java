package com.sdp.disclosure.rollup;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * 同一个品名、同一个度量、同一个时间段，各个地区判定完的结果（地区方向的追加屏蔽已经做完）。
 *
 * <p>一个格子在某个地区不单独显示，是因为样本不足还是因为追加隐藏，从结果里分不出来（PV-132 第 4 点）。
 */
public final class RegionalResult {

    private final Map<String, ResolvedTree> byRegion;

    RegionalResult(Map<String, ResolvedTree> byRegion) {
        this.byRegion = Collections.unmodifiableMap(new TreeMap<>(byRegion));
    }

    /** 有数据的地区的编码，从小到大。 */
    public Set<String> regions() {
        return byRegion.keySet();
    }

    /** 一个地区的结果；这个地区没有传树进来（没有数据）时为空。 */
    public Optional<ResolvedTree> tree(String region) {
        Objects.requireNonNull(region, "地区的编码不能为空");
        return Optional.ofNullable(byRegion.get(region));
    }

    /** 这个格子在这个地区是不是单独显示；地区没有数据时不是。 */
    public boolean isStandalone(String region, NodePath path) {
        ResolvedTree tree = byRegion.get(region);
        return tree != null && tree.isStandalone(path);
    }

    @Override
    public String toString() {
        return "RegionalResult[" + byRegion.size() + " 个地区，数值已隐去]";
    }
}
