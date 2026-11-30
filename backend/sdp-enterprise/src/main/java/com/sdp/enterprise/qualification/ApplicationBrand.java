package com.sdp.enterprise.qualification;

import java.util.List;
import java.util.Locale;

/**
 * 一份申请某一次提交申报的一个自有品牌，连同初审对它的决定。
 *
 * @param categoryCodes 适用的资格大类
 * @param aliases       这个品牌在 ERP 里的其他写法
 * @param linkDecision  初审的决定：关联到这家厂家还是不关联；还没有初审为 null
 * @param registered    是不是这家厂家现在登记的品牌
 */
public record ApplicationBrand(long brandId, long enterpriseId, String brandName, List<String> categoryCodes,
        BrandProofType proofType, List<String> aliases, Boolean linkDecision, boolean registered) {

    public ApplicationBrand {
        categoryCodes = categoryCodes == null ? List.of() : List.copyOf(categoryCodes);
        aliases = aliases == null ? List.of() : List.copyOf(aliases);
    }

    /** 归一后的品牌名，查重用。 */
    public String nameKey() {
        return nameKey(brandName);
    }

    /** 品牌名归一：去掉所有空白，英文转小写。 */
    public static String nameKey(String brandName) {
        return brandName == null ? "" : brandName.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }
}
