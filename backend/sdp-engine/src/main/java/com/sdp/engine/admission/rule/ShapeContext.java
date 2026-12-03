package com.sdp.engine.admission.rule;

import com.sdp.common.params.disclosure.DisclosureGranularity;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 判断一次查询要对着看的东西。
 *
 * @param today      今天的业务日期（东八区）
 * @param categories 这次查询涉及的大类和各自实际执行的披露粒度；至少一个
 * @param product    选定的那一个品名；没有选定单一品名时为 null
 */
public record ShapeContext(LocalDate today, List<CategoryContext> categories, ProductContext product) {

    public ShapeContext {
        Objects.requireNonNull(today, "today");
        categories = List.copyOf(categories);
        if (categories.isEmpty()) {
            throw new IllegalArgumentException("至少要涉及一个大类");
        }
    }

    /**
     * 一个大类。
     *
     * @param categoryCode 大类编码
     * @param granularity  这个大类实际执行的披露粒度，取自读取入口的 effective(大类编码)
     */
    public record CategoryContext(String categoryCode, DisclosureGranularity granularity) {

        public CategoryContext {
            Objects.requireNonNull(categoryCode, "categoryCode");
            Objects.requireNonNull(granularity, "granularity");
        }
    }

    /**
     * 选定的品名。
     *
     * @param productId    品名标识
     * @param categoryCode 所属大类的编码
     * @param depth        品名当前的标准化深度，1 到 5
     * @param longTail     是不是“其他品名”归口
     * @param templateDims 品名归属的统计维度模板有哪些维度（编码）
     */
    public record ProductContext(long productId, String categoryCode, int depth, boolean longTail,
                                 Set<String> templateDims) {

        public ProductContext {
            Objects.requireNonNull(categoryCode, "categoryCode");
            templateDims = Set.copyOf(templateDims);
        }
    }
}
