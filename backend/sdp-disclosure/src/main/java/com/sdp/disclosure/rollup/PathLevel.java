package com.sdp.disclosure.rollup;

import java.util.Objects;

/**
 * 披露层级路径里的一个层级（PRD 08 第 3.2 节），各列和主数据 {@code md_dim_rollup} 的一行相同。
 *
 * @param levelNo   第几级，1 是最细的一级，最后一级是品名
 * @param branchNo  这一级里的第几个层级，从 1 起；只有并存层级的那一级（型材，PV-113）有第 2 个
 * @param label     这一级叫什么
 * @param dim1Grain 第一维度到多细
 * @param dim2Grain 第二维度到多细
 */
public record PathLevel(int levelNo, int branchNo, String label, Grain dim1Grain, Grain dim2Grain) {

    public PathLevel {
        if (levelNo < 1 || branchNo < 1) {
            throw new IllegalArgumentException("级号和分支号都从 1 起");
        }
        Objects.requireNonNull(label, "层级的叫法不能为空");
        Objects.requireNonNull(dim1Grain, "第一维度的粒度不能为空");
        Objects.requireNonNull(dim2Grain, "第二维度的粒度不能为空");
        if (dim1Grain == Grain.NONE) {
            throw new IllegalArgumentException("第一维度每个模板都有，不能是“没有这个维度”");
        }
    }
}
