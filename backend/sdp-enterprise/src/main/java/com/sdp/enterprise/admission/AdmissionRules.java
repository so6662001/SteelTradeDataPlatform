package com.sdp.enterprise.admission;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.ports.PortErrorCode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 准入申请的规则：申报的内容合不合规，一份申请现在能下哪些结论。只算，不读写任何东西。
 *
 * <p>依据：AUTH-14（准入条件、受理范围、企业类型）、DN-129（经营大类至少一个、标出主营）、
 * DN-130（规模档分钢材和非钢材两项）、SM-03、原型准入审核弹窗（什么情况能选哪些结论）。
 */
public final class AdmissionRules {

    /** 一次最多申报多少个经营大类。 */
    public static final int MAX_CATEGORIES = 50;

    private static final Pattern CODE = Pattern.compile("[A-Z0-9_]{1,32}");
    private static final Pattern REGION_CODE = Pattern.compile("[0-9]{2,12}");

    private AdmissionRules() {
    }

    /** 申报里出现的大类编码，去掉重复的；格式不对的编码在这里就拒绝，不拿去问品类。 */
    public static Set<String> categoryCodes(AdmissionSubmission submission) {
        if (submission.categories().isEmpty() || submission.categories().size() > MAX_CATEGORIES) {
            throw invalid("经营大类要申报 1 到 " + MAX_CATEGORIES + " 个");
        }
        Set<String> codes = new HashSet<>();
        for (DeclaredCategory category : submission.categories()) {
            if (category == null || category.categoryCode() == null
                    || !CODE.matcher(category.categoryCode()).matches()) {
                throw invalid("经营大类的编码只能是大写字母、数字、下划线");
            }
            if (!codes.add(category.categoryCode())) {
                throw invalid("经营大类不能重复申报");
            }
        }
        return codes;
    }

    /**
     * 核对申报的内容，返回申报的每个大类连同它在品类里的情况，主营的排在最前，其余按申报的顺序。
     *
     * @param acceptance {@link #categoryCodes} 给出的编码各自的情况
     */
    public static List<EvaluatedCategory> validate(AdmissionSubmission submission,
            Map<String, CategoryAcceptance> acceptance) {
        categoryCodes(submission);
        if (submission.businessForm() == null) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING,
                    CommonErrorCode.REQUIRED_FIELD_MISSING.message() + "：businessForm");
        }
        List<EvaluatedCategory> evaluated = new ArrayList<>();
        int mains = 0;
        for (DeclaredCategory category : submission.categories()) {
            CategoryAcceptance found = acceptance.get(category.categoryCode());
            if (found == null || !found.declarable()) {
                throw new BizException(AdmissionErrorCode.ADMISSION_CATEGORY_INVALID);
            }
            if (category.main()) {
                mains++;
                evaluated.add(0, new EvaluatedCategory(category, found));
            } else {
                evaluated.add(new EvaluatedCategory(category, found));
            }
        }
        if (mains != 1) {
            throw new BizException(AdmissionErrorCode.ADMISSION_MAIN_CATEGORY_INVALID);
        }
        if (submission.regionCode() != null && !REGION_CODE.matcher(submission.regionCode()).matches()) {
            throw invalid("所在地要填行政区划代码");
        }
        requireTier(submission.steelScaleTier(), evaluated.stream().anyMatch(c -> c.acceptance().steel()));
        requireTier(submission.nonSteelScaleTier(), evaluated.stream().anyMatch(c -> !c.acceptance().steel()));
        return List.copyOf(evaluated);
    }

    private static void requireTier(String tier, boolean applicable) {
        if (tier == null) {
            return;
        }
        if (!CODE.matcher(tier).matches()) {
            throw invalid("规模档的档位编码只能是大写字母、数字、下划线");
        }
        if (!applicable) {
            throw new BizException(AdmissionErrorCode.ADMISSION_SCALE_TIER_MISMATCH);
        }
    }

    /** 只经营非钢材：申报的大类里没有钢材。 */
    public static boolean nonSteelOnly(Collection<EvaluatedCategory> categories) {
        return categories.stream().noneMatch(category -> category.acceptance().steel());
    }

    /** 申报的大类里至少有一个现在在受理范围内。 */
    public static boolean anyAccepted(Collection<EvaluatedCategory> categories) {
        return categories.stream().anyMatch(category -> category.acceptance().accepted());
    }

    /**
     * 这份申请现在不能通过的原因，四样都没有才能通过。
     *
     * @param certified          企业认证现在是不是已通过
     * @param agreementConfirmed 是不是已经确认了现行的《数据授权协议》
     */
    public static Set<ApproveBlocker> blockers(BusinessForm form, Collection<EvaluatedCategory> categories,
            boolean certified, boolean agreementConfirmed, AdmissionPolicy policy) {
        Set<ApproveBlocker> blockers = EnumSet.noneOf(ApproveBlocker.class);
        if (!anyAccepted(categories)) {
            blockers.add(ApproveBlocker.NO_ACCEPTED_CATEGORY);
        }
        if (!policy.admits(form)) {
            blockers.add(ApproveBlocker.FORM_NOT_ADMITTED);
        }
        if (!certified) {
            blockers.add(ApproveBlocker.NOT_CERTIFIED);
        }
        if (!agreementConfirmed) {
            blockers.add(ApproveBlocker.AGREEMENT_NOT_CONFIRMED);
        }
        return blockers;
    }

    /**
     * 现在能下的结论（页面据此给按钮），和 {@link #requireAllowed} 是同一套规则：
     * 大类全部不在受理范围内的只能登记意向；否则企业类型没纳入的只能暂缓；否则四个条件都满足的能通过；
     * 退回补充对待审核的申请总是可以。不在待审核的一个都不能下。
     */
    public static List<AdmissionConclusion> allowedConclusions(AdmissionStatus status, Set<ApproveBlocker> blockers) {
        if (status != AdmissionStatus.PENDING) {
            return List.of();
        }
        if (blockers.contains(ApproveBlocker.NO_ACCEPTED_CATEGORY)) {
            return List.of(AdmissionConclusion.REGISTER_INTENT, AdmissionConclusion.RETURN);
        }
        if (blockers.contains(ApproveBlocker.FORM_NOT_ADMITTED)) {
            return List.of(AdmissionConclusion.DEFER, AdmissionConclusion.RETURN);
        }
        if (blockers.isEmpty()) {
            return List.of(AdmissionConclusion.APPROVE, AdmissionConclusion.RETURN);
        }
        return List.of(AdmissionConclusion.RETURN);
    }

    /**
     * 这个结论现在能不能下；不能的各有错误码。只看条件，状态由 {@link AdmissionStateMachine} 管。
     *
     * @param supplementItems 退回补充时要补充的内容
     */
    public static void requireAllowed(AdmissionConclusion conclusion, Set<ApproveBlocker> blockers,
            Collection<SupplementItem> supplementItems) {
        switch (conclusion) {
            case APPROVE -> {
                for (ApproveBlocker blocker : ApproveBlocker.values()) {
                    if (blockers.contains(blocker)) {
                        throw blocker.errorCode() == null
                                ? new BizException(PortErrorCode.ENTERPRISE_NOT_CERTIFIED)
                                : new BizException(blocker.errorCode());
                    }
                }
            }
            case REGISTER_INTENT -> {
                if (!blockers.contains(ApproveBlocker.NO_ACCEPTED_CATEGORY)) {
                    throw new BizException(AdmissionErrorCode.ADMISSION_INTENT_NOT_APPLICABLE);
                }
            }
            case DEFER -> {
                if (blockers.contains(ApproveBlocker.NO_ACCEPTED_CATEGORY)
                        || !blockers.contains(ApproveBlocker.FORM_NOT_ADMITTED)) {
                    throw new BizException(AdmissionErrorCode.ADMISSION_DEFER_NOT_APPLICABLE);
                }
            }
            case RETURN -> {
                if (supplementItems == null || supplementItems.isEmpty()) {
                    throw new BizException(AdmissionErrorCode.ADMISSION_SUPPLEMENT_REQUIRED);
                }
            }
            default -> throw new IllegalStateException("没有处理的结论：" + conclusion);
        }
    }

    private static BizException invalid(String detail) {
        return new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, detail);
    }
}
