package com.sdp.enterprise.qualification;

import java.util.List;

/**
 * 领域事件：一份厂家资格申请（首次申请或到期复核）复核通过了，资格大类和品牌已经登记。
 *
 * <p>在那次复核的业务库事务提交以后才发（回滚了不发），在复核人的请求线程里同步发：订阅方拿得到登录的复核人。
 * 订阅方出错只记日志，不影响已经生效的复核，也不重发——订阅方要做的事得是“以后还能补”的。
 *
 * @param applicationNo 申请编号，给订阅方当关联单号
 * @param renewal       是不是到期复核
 * @param categoryCodes 这次复核以后登记着的资格大类
 * @param brands        这次复核登记到这家厂家名下的自有品牌（初审决定关联的那些）
 */
public record QualificationApproved(long qualificationId, long enterpriseId, long applicationId, String applicationNo,
        boolean renewal, List<String> categoryCodes, List<ApprovedBrand> brands) {

    public QualificationApproved {
        categoryCodes = List.copyOf(categoryCodes);
        brands = List.copyOf(brands);
    }

    /**
     * 登记到厂家名下的一个自有品牌。
     *
     * @param brandName     企业申报的品牌名称
     * @param categoryCodes 申报时选的适用的资格大类
     * @param proofType     归属证明是哪一种
     */
    public record ApprovedBrand(String brandName, List<String> categoryCodes, BrandProofType proofType) {

        public ApprovedBrand {
            categoryCodes = List.copyOf(categoryCodes);
        }
    }
}
