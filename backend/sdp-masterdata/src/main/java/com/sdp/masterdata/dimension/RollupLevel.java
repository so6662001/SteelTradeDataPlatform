package com.sdp.masterdata.dimension;

/**
 * 一个模板的披露层级路径里的一个层级（PRD 08 第 3.2 节）。样本不足时沿路径逐级往上，方向由模板定。
 *
 * @param templateId 模板标识
 * @param levelNo    第几级，1 是最细的一级，最后一级是品名
 * @param branchNo   这一级里的第几个层级，从 1 起；只有并存层级的那一级（型材，PV-113）有第 2 个
 * @param label      这一级叫什么
 * @param dim1Grain  第一维度到多细
 * @param dim2Grain  第二维度到多细
 */
public record RollupLevel(long templateId, int levelNo, int branchNo, String label, Grain dim1Grain,
                          Grain dim2Grain) {

    /** 一个维度在某一级到多细。 */
    public enum Grain {
        /** 单一规格或实际取值。 */
        VALUE,
        /** 段。 */
        BAND,
        /** 不分。 */
        ALL,
        /** 模板没有这个维度。 */
        NONE
    }
}
