package com.sdp.masterdata.category;

import java.util.List;

/**
 * 一个统计维度模板（PRD 05 第 3 节 DIMENSION_TEMPLATE）。五个：建材、板材、管材、型材、其他。
 * 每个品名归属其中一个，于是“这个品名用哪些统计维度”就是模板的 {@link #dims()}。
 *
 * <p>这里只有维度是哪几个、顺序、必不必填。维度的取值表、分段、披露层级路径由 T-M1-02 做，
 * 用模板标识加 {@link Dim#dimCode()} 指到这里的一个维度。
 *
 * @param templateId     模板标识
 * @param code           模板编码
 * @param name           名称
 * @param allowsQuantity 能不能用于按数量计量的品名；前四个模板只用于吨位
 * @param sortNo         排序号
 * @param dims           模板的维度，按顺序
 */
public record DimensionTemplate(long templateId, String code, String name, boolean allowsQuantity, int sortNo,
                                List<Dim> dims) {

    /** “型材”模板的编码：只有归属它的品名能配第二维度。 */
    public static final String SECTION = "SECTION";
    /** “其他”模板的编码：归口项挂在它上面。 */
    public static final String OTHER = "OTHER";

    public DimensionTemplate {
        dims = List.copyOf(dims);
    }

    /** 维度的取值是哪一类。 */
    public enum ValueKind {
        /** 离散。 */
        DISCRETE,
        /** 连续。 */
        CONTINUOUS
    }

    /**
     * 模板里的一个维度。
     *
     * @param dimId     维度标识
     * @param seq       在模板里排第几，从 1 起
     * @param dimCode   维度编码，在一个模板里不重复
     * @param name      名称
     * @param valueKind 离散还是连续
     * @param unit      单位；没有单位时为 null
     * @param apiField  下游上传时用的字段名
     * @param required  是不是必备维度
     * @param note      说明；没有时为 null
     */
    public record Dim(long dimId, int seq, String dimCode, String name, ValueKind valueKind, String unit,
                      String apiField, boolean required, String note) {
    }

    public boolean section() {
        return SECTION.equals(code);
    }
}
