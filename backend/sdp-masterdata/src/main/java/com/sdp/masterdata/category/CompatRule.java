package com.sdp.masterdata.category;

/**
 * 一条品名与材质的兼容性规则（MD-13）：这个品名配这个材质合法还是不合法，不合法时这一行数据怎么处理。
 * 用于映射推荐和质量校验。
 *
 * @param compatId     规则标识
 * @param productId    品名标识
 * @param materialCode 材质的标准牌号（文字）。材质字典由 T-M1-03 做，用标准牌号对到这里
 * @param verdict      合法还是不合法
 * @param specRange    规格取值范围的说明，只是给人看的文字，不参与判定；不限规格时为 null
 * @param handling     不符合时的处理；合法组合是 {@link Handling#NONE}
 */
public record CompatRule(long compatId, long productId, String materialCode, Verdict verdict, String specRange,
                         Handling handling) {

    /** 判定。 */
    public enum Verdict {
        LEGAL,
        ILLEGAL
    }

    /** 不符合时的处理（PG-O07“兼容性规则”一栏里的两种）。 */
    public enum Handling {
        /** 不处理：合法组合。 */
        NONE,
        /** 该行校验失败，进入失败明细，提示企业核对品名或材质。 */
        FAIL_ROW,
        /** 规格解析结果置空，进入待映射队列。 */
        TO_MAPPING_QUEUE
    }
}
