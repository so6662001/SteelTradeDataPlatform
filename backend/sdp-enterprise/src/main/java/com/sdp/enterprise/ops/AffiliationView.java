package com.sdp.enterprise.ops;

import com.sdp.enterprise.EnterpriseProfile;
import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerMember;

/**
 * 一条关联关系（集团归并关系），连同它两头的名称，给运营后台显示用。
 *
 * @param member     归并关系
 * @param buyer      归并到的购买主体
 * @param enterprise 被归并的关联企业的档案
 */
public record AffiliationView(BuyerMember member, Buyer buyer, EnterpriseProfile enterprise) {
}
