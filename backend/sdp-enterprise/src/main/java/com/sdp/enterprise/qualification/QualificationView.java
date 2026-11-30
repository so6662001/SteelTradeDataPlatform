package com.sdp.enterprise.qualification;

import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import java.util.List;
import java.util.Map;

/**
 * 一家厂家的资格现在的样子（厂家端“厂家资格认证”页、运营看一份资格都用它）。
 *
 * @param status        资格状态；没有申请过是未申请
 * @param qualification 资格；没有申请过为 null
 * @param categories    现在登记着的资格大类（移除了的不在）；没有通过过是空的
 * @param brands        现在登记的品牌
 * @param application   最近一份申请连同申报的内容；没有申请过为 null
 * @param records       审核与变更记录，新的在前
 * @param submitKind    厂家现在按“提交”是在做什么；现在不能提交为 null
 * @param remainingDays 离有效期至还有几天（过了是负数）；没有有效期为 null
 * @param remindDays    到期前几天各提醒一次
 * @param catalog       上面出现的大类在品类树里现在的情况，取名称用
 */
public record QualificationView(QualificationStatus status, MillQualification qualification,
        List<RegisteredCategory> categories, List<ApplicationBrand> brands, ApplicationView application,
        List<ReviewRecord> records, SubmitKind submitKind, Long remainingDays, List<Integer> remindDays,
        Map<String, CategoryOption> catalog) {

    public QualificationView {
        categories = List.copyOf(categories);
        brands = List.copyOf(brands);
        records = List.copyOf(records);
        remindDays = List.copyOf(remindDays);
        catalog = Map.copyOf(catalog);
    }

    /** 厂家按“提交”是在做什么。 */
    public enum SubmitKind {
        /** 第一次提交申请。 */
        FIRST,
        /** 运营要求补充以后重新提交（首次申请、到期复核都有）。 */
        SUPPLEMENT,
        /** 驳回、撤销以后重新申请。 */
        REAPPLY,
        /** 提交到期复核的材料。 */
        RENEWAL
    }
}
