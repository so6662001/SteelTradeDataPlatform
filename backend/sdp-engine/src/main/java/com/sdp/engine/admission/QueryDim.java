package com.sdp.engine.admission;

import java.util.Locale;
import java.util.Optional;

/**
 * 查询可以用的维度。清单以外的编码一律拒绝：新加一个维度要先在这里登记，并想清楚它归哪一组。
 *
 * <p>品名以下的几个（材质和统计维度模板的维度）编码和主数据里模板维度的编码一致。规格到“段”还是到“实际取值”
 * 不在这里分：那是披露层级路径的事（PRD 08 第 3 节），由合并上卷按品名的配置定。
 */
public enum QueryDim {

    /** 大类。 */
    CATEGORY(Group.CATEGORY, true, true),
    /** 品名。 */
    PRODUCT(Group.PRODUCT, true, true),

    /** 材质。V0.14：算品名以下。 */
    MATERIAL(Group.SUB_PRODUCT, true, true),
    /** 规格（建材的公称直径、管材的外径或公称口径、型材的型号）。 */
    SPEC(Group.SUB_PRODUCT, true, true),
    /** 厚度（板材）。 */
    THICKNESS(Group.SUB_PRODUCT, true, true),
    /** 宽度（板材）。 */
    WIDTH(Group.SUB_PRODUCT, true, true),
    /** 壁厚（管材）。 */
    WALL_THICKNESS(Group.SUB_PRODUCT, true, true),
    /** 型材的第二维度（公斤段或负差段）。 */
    DIM2(Group.SUB_PRODUCT, true, true),

    /** 全国。只能作行、列，不改变任何范围。 */
    NATION(Group.REGION, true, false),
    /** 省。 */
    PROVINCE(Group.REGION, true, true),
    /** 地级市。 */
    CITY(Group.REGION, true, true),
    /** 上游自定义的销售大区。 */
    SALES_REGION(Group.REGION, true, true),

    /** 时间。按哪个粒度展开看 {@link QueryShape#timeGrain()}；时间范围不在筛选条件里。 */
    TIME(Group.TIME, true, false),
    /** 品牌：只有“本厂”和“其他品牌”两个成员（PV-57）。 */
    BRAND(Group.BRAND, true, true),
    /** 指标（销量、库存量等）。选哪些指标由各出口自己管，这里只认它可以作行、列。 */
    MEASURE(Group.MEASURE, true, false);

    /** 维度归哪一组。 */
    public enum Group {
        CATEGORY, PRODUCT, SUB_PRODUCT, REGION, TIME, BRAND, MEASURE
    }

    private final Group group;
    private final boolean axis;
    private final boolean filterable;

    QueryDim(Group group, boolean axis, boolean filterable) {
        this.group = group;
        this.axis = axis;
        this.filterable = filterable;
    }

    public Group group() {
        return group;
    }

    /** 能不能作行、列。 */
    public boolean axis() {
        return axis;
    }

    /** 能不能设筛选条件。 */
    public boolean filterable() {
        return filterable;
    }

    /** 品名以下的层级：材质、规格、厚度、宽度、壁厚、第二维度。 */
    public boolean subProduct() {
        return group == Group.SUB_PRODUCT;
    }

    /** 全国以外的地区：省、地级市、销售大区。 */
    public boolean subNational() {
        return group == Group.REGION && this != NATION;
    }

    /** 按编码找；不认识的返回空。编码只认大写的写法，前后的空白不算。 */
    public static Optional<QueryDim> ofCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        String trimmed = code.trim();
        if (!trimmed.equals(trimmed.toUpperCase(Locale.ROOT))) {
            return Optional.empty();
        }
        for (QueryDim dim : values()) {
            if (dim.name().equals(trimmed)) {
                return Optional.of(dim);
            }
        }
        return Optional.empty();
    }
}
