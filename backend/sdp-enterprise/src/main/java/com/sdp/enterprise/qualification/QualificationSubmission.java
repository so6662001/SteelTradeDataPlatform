package com.sdp.enterprise.qualification;

import java.util.List;

/**
 * 厂家提交的申报内容（UP-113，原型申请表）。
 *
 * @param categories 申报的资格大类和各自的自产品名
 * @param brands     自有品牌
 * @param materials  证明材料：先上传拿到材料标识，这里指明每份对应材料清单的哪一项
 * @param affiliates 集团关联企业的名称，一家一项
 * @param committed  有没有勾选承诺
 */
public record QualificationSubmission(List<DeclaredCategory> categories, List<DeclaredBrand> brands,
        List<DeclaredMaterial> materials, List<String> affiliates, boolean committed) {

    public QualificationSubmission {
        categories = categories == null ? List.of() : List.copyOf(categories);
        brands = brands == null ? List.of() : List.copyOf(brands);
        materials = materials == null ? List.of() : List.copyOf(materials);
        affiliates = affiliates == null ? List.of() : List.copyOf(affiliates);
    }

    /** 申报的一个资格大类。 */
    public record DeclaredCategory(String categoryCode, List<Long> productIds) {

        public DeclaredCategory {
            productIds = productIds == null ? List.of() : List.copyOf(productIds);
        }
    }

    /** 申报的一个自有品牌。 */
    public record DeclaredBrand(String name, List<String> categoryCodes, BrandProofType proofType,
            List<String> aliases) {

        public DeclaredBrand {
            categoryCodes = categoryCodes == null ? List.of() : List.copyOf(categoryCodes);
            aliases = aliases == null ? List.of() : List.copyOf(aliases);
        }
    }

    /**
     * 一份证明材料用在哪里。
     *
     * @param categoryCode 分大类的清单项要指明是哪个申报的大类；不分大类的不给
     */
    public record DeclaredMaterial(long materialId, long itemId, String categoryCode) {
    }
}
