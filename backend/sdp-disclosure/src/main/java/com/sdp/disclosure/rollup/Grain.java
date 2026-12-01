package com.sdp.disclosure.rollup;

/**
 * 一个维度在路径的某一级到多细。名字和主数据 {@code md_dim_rollup} 的 {@code dim1_grain}、{@code dim2_grain}
 * 两列的取值相同（这个模块不能依赖主数据模块，调用方按名字转换）。
 */
public enum Grain {
    /** 单一规格或实际取值。 */
    VALUE,
    /** 段。 */
    BAND,
    /** 不分。 */
    ALL,
    /** 模板没有这个维度。 */
    NONE;

    /** 从细到粗的次序；没有这个维度时不参与比较。 */
    int coarseness() {
        return ordinal();
    }
}
