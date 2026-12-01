package com.sdp.disclosure.rollup;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 一个格子在品名之下的位置：从品名往下各级成员的标识。品名自己是空的路径。
 *
 * <p>同一个格子在不同地区、不同时间点的树里用同一条路径认（管材的 {@code ["DN50", "3.5"]} 就是
 * “DN50 × 3.5”这个格子），地区方向和时间方向的处理都靠它对上。
 *
 * @param keys 自上而下各级成员的标识
 */
public record NodePath(List<String> keys) {

    private static final NodePath ROOT = new NodePath(List.of());

    public NodePath {
        keys = List.copyOf(keys);
    }

    /** 品名这一级。 */
    public static NodePath root() {
        return ROOT;
    }

    public static NodePath of(String... keys) {
        return new NodePath(List.of(keys));
    }

    public NodePath child(String key) {
        Objects.requireNonNull(key, "成员的标识不能为空");
        List<String> next = new ArrayList<>(keys);
        next.add(key);
        return new NodePath(next);
    }

    public boolean isRoot() {
        return keys.isEmpty();
    }

    /** 上一级的路径。品名没有上一级。 */
    public NodePath parent() {
        if (keys.isEmpty()) {
            throw new IllegalStateException("品名没有上一级");
        }
        return new NodePath(keys.subList(0, keys.size() - 1));
    }

    /** 在品名之下第几级；品名是 0。 */
    public int depth() {
        return keys.size();
    }
}
