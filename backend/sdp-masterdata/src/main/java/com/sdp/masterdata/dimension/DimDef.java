package com.sdp.masterdata.dimension;

/**
 * 一个统计维度的定义补充：对上游怎么披露、取值来自哪里、上报的写法怎么归一。
 * 维度本身（名称、单位、接口字段）在品类树的模板里（{@code DimensionTemplate.Dim}），用 dimId 对上。
 *
 * @param dimId        维度标识
 * @param productId    0 表示模板里这个维度的默认定义；不是 0 表示这个品名另有的定义
 * @param discloseMode 对上游按分段还是按实际取值披露
 * @param valueSource  取值来自哪里
 * @param specNorm     上报的写法怎么归一
 * @param roundScale   数值修约到几位小数；不是数值的维度为 null
 * @param otherLabel   不在取值表里的归到哪个成员，如“其他壁厚”；没有这个成员的为 null
 * @param blankLabel   没有填的归到哪个成员，如“未填壁厚”“未分段”；没有这个成员的为 null
 */
public record DimDef(long dimId, long productId, DiscloseMode discloseMode, ValueSource valueSource,
                     SpecNorm specNorm, Integer roundScale, String otherLabel, String blankLabel) {

    /** 对上游怎么披露。 */
    public enum DiscloseMode {
        /** 有分段：规格归到规格段，连续的数值只到段（建材、型材、其他品类）。 */
        BANDED,
        /** 不分段，按实际取值（管材、板材，G-01）。 */
        ACTUAL
    }

    /** 取值来自哪里。 */
    public enum ValueSource {
        /** 标准规格清单。 */
        SPEC_LIST,
        /** 标准取值表。 */
        VALUE_TABLE,
        /** 按品名配置的公斤段或负差段（型材的第二维度），取值就是分段字典里的段。 */
        PRODUCT_DIM2,
        /** 材质字典。只记来源，取值不在这个包的表里。 */
        MATERIAL_DICT,
        /** 生产厂家与品牌字典。只记来源，取值不在这个包的表里。 */
        MILL_BRAND_DICT;

        /** 取值是不是在这个包的标准规格清单、标准取值表里维护。 */
        public boolean listed() {
            return this == SPEC_LIST || this == VALUE_TABLE;
        }
    }

    /** 上报的写法怎么归一。归一方式相同的品名是一个“品名族”，共用规格合并组或公称口径与外径对照表。 */
    public enum SpecNorm {
        /** 统一写法以后和清单精确匹配（含别名）。 */
        EXACT,
        /** 数值修约以后和取值表精确匹配，不就近归并（PV-110）。 */
        NUMERIC,
        /** 方矩管的边长：小边在前（MD-36），再看在不在规格合并组里（MD-37）。 */
        SQUARE_TUBE,
        /** 公称口径：外径、英制俗称按对照表归到公称口径（MD-38）。 */
        NOMINAL_DN,
        /** 外径。 */
        OUTER_DIAMETER,
        /** 不归一。 */
        NONE;

        /** 这一族的品名有没有规格合并组。 */
        public boolean mergeable() {
            return this == SQUARE_TUBE;
        }
    }
}
