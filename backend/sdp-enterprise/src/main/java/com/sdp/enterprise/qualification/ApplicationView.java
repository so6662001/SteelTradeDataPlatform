package com.sdp.enterprise.qualification;

import java.util.List;

/**
 * 一份申请连同最近一次提交申报的内容。
 */
public record ApplicationView(QualificationApplication application, List<ApplicationCategory> categories,
        List<ApplicationBrand> brands, List<ApplicationMaterial> materials) {

    public ApplicationView {
        categories = List.copyOf(categories);
        brands = List.copyOf(brands);
        materials = List.copyOf(materials);
    }
}
