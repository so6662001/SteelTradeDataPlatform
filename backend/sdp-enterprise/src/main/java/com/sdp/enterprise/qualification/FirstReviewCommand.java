package com.sdp.enterprise.qualification;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 初审的内容（OP-25，原型审核弹窗）。结论是通过时下面各项都要给全；驳回、要求补充时只有依据必填，别的给了就记下。
 *
 * @param result     结论：通过（转复核）、驳回、要求补充
 * @param basis      依据。驳回写理由，要求补充写要补什么
 * @param checks     四项审核内容各自满足不满足
 * @param materials  证明材料逐项核对的结论
 * @param categories 逐个申报的大类的结论和核实的自产品名
 * @param brands     每个申报的品牌关联不关联
 * @param affiliates 核对后登记的集团关联企业名称
 * @param validTo    有效期至
 */
public record FirstReviewCommand(ReviewResult result, String basis, Map<ReviewCheck, Boolean> checks,
        List<MaterialCheck> materials, List<CategoryConclusion> categories, List<BrandLink> brands,
        List<String> affiliates, LocalDate validTo) {

    public FirstReviewCommand {
        checks = checks == null ? Map.of() : Map.copyOf(checks);
        materials = materials == null ? List.of() : List.copyOf(materials);
        categories = categories == null ? List.of() : List.copyOf(categories);
        brands = brands == null ? List.of() : List.copyOf(brands);
        affiliates = affiliates == null ? List.of() : List.copyOf(affiliates);
    }

    /** 一份材料核对的结论。 */
    public record MaterialCheck(long materialId, MaterialVerdict verdict) {
    }

    /** 一个申报的大类的结论。登记的要给核实的自产品名。 */
    public record CategoryConclusion(String categoryCode, CategoryDecision decision, List<Long> productIds) {

        public CategoryConclusion {
            productIds = productIds == null ? List.of() : List.copyOf(productIds);
        }
    }

    /** 一个申报的品牌关联不关联。 */
    public record BrandLink(long brandId, boolean link) {
    }
}
