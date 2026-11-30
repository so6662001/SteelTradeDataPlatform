package com.sdp.masterdata.category;

/**
 * 一个标准品名（PRD 05 第 3 节 PRODUCT，标准化深度在 PRODUCT_CONFIG）。
 *
 * @param productId    品名标识
 * @param categoryId   所属大类
 * @param name         标准品名；归口项固定叫“其他品名”
 * @param templateId   归属的统计维度模板
 * @param quantityUnit 标准数量单位；按吨位计量的品名和归口项为 null
 * @param dim2Type     型材的第二维度；不是型材模板的品名、或者还没有配置时为 null
 * @param kgBasis      第二维度是公斤段时的公斤数口径；别的情况为 null
 * @param longTail     是不是所在大类的“其他品名”归口（MD-15）
 * @param depth        标准化深度，1 到 5；归口项固定是 1
 * @param sortNo       在大类里的排序号
 * @param status       启用还是停用
 * @param rowVersion   行的版本号，每次变更加 1
 */
public record Product(long productId, long categoryId, String name, long templateId, String quantityUnit,
                      Dim2Type dim2Type, KgBasis kgBasis, boolean longTail, int depth, int sortNo,
                      CategoryStatus status, int rowVersion) {

    /** 型材的第二维度用哪一种。一个品名只用一种（已确认，2026-11-25）。 */
    public enum Dim2Type {
        /** 公斤段。 */
        KG,
        /** 负差段。 */
        NEG_TOLERANCE
    }

    /** 公斤数的口径。 */
    public enum KgBasis {
        /** 每米重量。 */
        PER_METER,
        /** 单支重量。 */
        PER_PIECE
    }

    public boolean enabled() {
        return status == CategoryStatus.ENABLED;
    }
}
