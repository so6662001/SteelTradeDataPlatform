package com.sdp.enterprise.qualification;

import java.time.LocalDate;
import java.util.List;

/**
 * 一家厂家登记的一个资格大类（PRD 05 的 QUALIFICATION_CATEGORY）。
 *
 * @param productIds 核实的自产品名
 * @param active     这一行是不是还登记着（到期复核时不再登记的是 false）
 * @param validTo    这个大类的有效期至（含当天）
 */
public record RegisteredCategory(long qualificationId, long enterpriseId, String categoryCode, boolean steel,
        List<Long> productIds, boolean active, LocalDate validFrom, LocalDate validTo, long sourceApplicationId) {

    public RegisteredCategory {
        productIds = productIds == null ? List.of() : List.copyOf(productIds);
    }

    /** 这一行自己在这一天是不是有效。整体资格是不是“已通过”由调用方另看。 */
    public boolean validOn(LocalDate day) {
        return active && !day.isAfter(validTo);
    }
}
