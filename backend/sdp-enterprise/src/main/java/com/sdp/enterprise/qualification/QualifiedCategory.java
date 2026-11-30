package com.sdp.enterprise.qualification;

import java.time.LocalDate;
import java.util.List;

/**
 * 现在有效的一个资格大类：给可见范围、数据池、查询这些后面的功能用。
 *
 * @param categoryCode       大类编码
 * @param steel              登记时这个大类是不是钢材
 * @param productIds         核实的自产品名；几家成员都登记了这个大类的，是它们的并集
 * @param validTo            有效期至（含当天）；几家成员都登记了的，取最晚的
 * @param sourceEnterpriseIds 这个大类的资格来自哪几家成员企业
 */
public record QualifiedCategory(String categoryCode, boolean steel, List<Long> productIds, LocalDate validTo,
        List<Long> sourceEnterpriseIds) {

    public QualifiedCategory {
        productIds = List.copyOf(productIds);
        sourceEnterpriseIds = List.copyOf(sourceEnterpriseIds);
    }
}
