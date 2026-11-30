package com.sdp.masterdata.dimension;

import java.math.BigDecimal;
import java.util.List;

/**
 * 一个上报的规格写法归一以后的结果（MD-20、MD-33 至 MD-39，PRD 08 第 3.3、3.4 节）。
 *
 * <p>{@link #pending} 为真时没有归一成：第一维度对不上标准规格清单、识别不出来，或者一个数值既可能是公称口径又可能是外径。
 * 这样的行进待归一队列、不参与聚合（上传那边记 PENDING_MAPPING，DQ-29），{@link #dim1}、{@link #dim2} 都是 null。
 *
 * @param productId        品名
 * @param text             统一了乘号和直径符号以后的写法
 * @param pending          是不是没有归一成、要进待归一队列
 * @param pendingReason    没有归一成的原因；归一成了为 null
 * @param dim1             第一维度的结果
 * @param dim2             第二维度的结果；规格写法里不带第二维度的模板（建材、型材、其他品类）为 null
 * @param specCode         归到的那一个标准规格（合并以前的）；第一维度不是规格、或者不在清单里的为 null
 * @param mergeGroup       所在规格合并组的名称；不在合并组里为 null。在合并组里时 {@code dim1.label()} 就是它
 * @param stdOuterDiameter 按公称口径归一时，这个公称口径的标准外径；别的情况为 null
 * @param extra            规格写法里维度以外的内容，如板材的“卷”“定尺 6000”；没有时为 null
 * @param steps            每一步做了什么，给“试一试”和上传自查看
 */
public record NormalizedSpec(long productId, String text, boolean pending, String pendingReason, DimValue dim1,
                             DimValue dim2, String specCode, String mergeGroup, BigDecimal stdOuterDiameter,
                             String extra, List<String> steps) {

    /** 上传校验的提示码：取值不在标准取值表内（DQ-26）。 */
    public static final String HINT_VALUE_UNLISTED = "DIM_VALUE_UNLISTED";
    /** 上传校验的提示码：第二维度缺失（DQ-16）。 */
    public static final String HINT_UNBANDED = "DIM_UNBANDED";

    public NormalizedSpec {
        steps = List.copyOf(steps);
    }

    /** 一个维度上落到了哪里。 */
    public enum Kind {
        /** 对上了清单或取值表里已启用的一个取值。 */
        MATCHED,
        /** 数值不在标准取值表内，归“其他壁厚”这样的成员；照常入库，同时进候选取值清单（MD-27）。 */
        OTHER,
        /** 没有填，归“未填壁厚”这样的成员。 */
        BLANK,
        /** 规格不在标准规格清单内，按原写法保留，只参与规格段及以上层级（建材、型材、其他品类）。 */
        UNLISTED
    }

    /**
     * 一个维度的结果。
     *
     * @param dimId    维度标识
     * @param dimName  维度名称
     * @param kind     落到了哪里
     * @param valueId  对上的标准取值；没有对上为 null
     * @param code     对上的标准取值的标准写法；没有对上为 null
     * @param label    对上游显示成什么：取值的显示写法、合并组的名称、“其他壁厚”“未填壁厚”，或者原写法
     * @param bandName 落在分段字典的哪一段；这个维度不分段、或者落不到任何一段为 null
     * @param hint     要给上传的一方的提示码；没有为 null
     */
    public record DimValue(long dimId, String dimName, Kind kind, Long valueId, String code, String label,
                           String bandName, String hint) {
    }

    /** 有没有哪个维度的数值不在标准取值表内。 */
    public boolean hasUnlistedValue() {
        return (dim1 != null && dim1.kind() == Kind.OTHER) || (dim2 != null && dim2.kind() == Kind.OTHER);
    }
}
