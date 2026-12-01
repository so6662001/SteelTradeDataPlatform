package com.sdp.disclosure.rollup;

/**
 * 一个格子在结果里的样子。除了 {@link #STANDALONE}，其余几种给上游看都是“不单独显示”，不带原因：
 * 是样本不足、占比过高、没有数据、被拉去作伴，还是因为别的地区、别的时间点被追加隐藏，从状态上分不出来（PV-88、PV-132）。
 */
public enum NodeState {

    /** 单独显示，带自己的数。 */
    STANDALONE,

    /** 并进了上一级的“其他（合并披露）”。页面上标“已合并”；它下面各级不展开。 */
    MERGED,

    /** 所在的一组整组上卷：只显示上一级那一行，带“已上卷”标识。 */
    ROLLED_UP,

    /** 上面某一级已经不单独显示（被合并或已上卷），这一级跟着不显示。 */
    NOT_EXPANDED,

    /** 只用于品名：品名一级仍不满足门槛，整个品名屏蔽。 */
    MASKED;

    public boolean standalone() {
        return this == STANDALONE;
    }
}
