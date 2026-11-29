package com.sdp.enterprise.buyer;

import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 购买主体和集团归并的查询入口，给后面的任务用：数据池、名额按购买主体算，可见范围取成员企业的并集，
 * 名录标注“关联企业”，带动奖励的有效带动户排除关联方。
 *
 * <p>这里不检查权限和数据范围：调用的一方负责只查当前登录的人可以看的购买主体（上游按登录主体所属的购买主体，
 * 用 {@link #buyerOf} 从登录的企业得到，不接受前端传入）。
 *
 * <p>“已生效”的归并才算数：待复核的关联企业不算成员，不影响“家数”。
 */
public class BuyerQueries {

    /** 一个购买主体下最多登记多少家没结束的关联企业。 */
    public static final int MAX_MEMBERS = 200;

    private final JdbcBuyerStore buyers;

    public BuyerQueries(JdbcBuyerStore buyers) {
        this.buyers = buyers;
    }

    public Optional<Buyer> find(long buyerId) {
        return buyers.findBuyer(buyerId);
    }

    /**
     * 这家企业现在算在哪个购买主体下：归并已生效的，是归并到的那个；否则是以它自己为本部的那个。
     * 没有上游身份、也没有被归并的企业没有购买主体。
     */
    public Optional<Buyer> buyerOf(long enterpriseId) {
        Optional<BuyerMember> affiliation = affiliationOf(enterpriseId);
        if (affiliation.isPresent()) {
            return buyers.findBuyer(affiliation.get().buyerId());
        }
        return buyers.findBuyerByPrincipal(enterpriseId).filter(buyer -> buyer.status() == BuyerStatus.ACTIVE);
    }

    /** 这家企业已生效的归并关系：它是哪个购买主体的关联企业、什么角色。不是关联企业时为空。 */
    public Optional<BuyerMember> affiliationOf(long enterpriseId) {
        return buyers.findOpenMemberOf(enterpriseId).filter(member -> member.status() == MemberStatus.ACTIVE);
    }

    /** 这家企业没结束的归并关系：待复核的也算。运营后台看一家企业的归并情况用；算“家数”、定可见范围不要用这个。 */
    public Optional<BuyerMember> openAffiliationOf(long enterpriseId) {
        return buyers.findOpenMemberOf(enterpriseId);
    }

    /** 一组企业里已生效的归并关系（一次最多 {@link JdbcBuyerStore#MAX_IDS} 家）。列表页标注“关联集团”用。 */
    public List<BuyerMember> affiliationsOf(Collection<Long> enterpriseIds) {
        return buyers.findOpenMembersOf(enterpriseIds).stream()
                .filter(member -> member.status() == MemberStatus.ACTIVE).toList();
    }

    /** 一个购买主体下没结束的归并关系：已生效的在前，待复核的在后。 */
    public List<BuyerMember> membersOf(long buyerId) {
        List<BuyerMember> members = new ArrayList<>(buyers.findMembers(buyerId, MemberStatus.ACTIVE, MAX_MEMBERS));
        members.addAll(buyers.findMembers(buyerId, MemberStatus.PENDING_REVIEW, MAX_MEMBERS));
        return members;
    }

    /** 一个购买主体下的全部成员企业：本部加上已生效的关联企业。可见范围取并集、判断是不是同一个购买主体用。 */
    public List<Long> enterpriseIdsOf(long buyerId) {
        Optional<Buyer> buyer = buyers.findBuyer(buyerId);
        if (buyer.isEmpty()) {
            return List.of();
        }
        List<Long> enterpriseIds = new ArrayList<>();
        enterpriseIds.add(buyer.get().principalEnterpriseId());
        buyers.findMembers(buyerId, MemberStatus.ACTIVE, MAX_MEMBERS)
                .forEach(member -> enterpriseIds.add(member.enterpriseId()));
        return enterpriseIds;
    }

    /** “家数”：现在有多少个购买主体。一个集团算一家，被归并的企业不另算。 */
    public long countActiveBuyers() {
        return buyers.countActiveBuyers();
    }

    /** 有效的购买主体，新建的在前，键集翻页。 */
    public KeysetPage<Buyer> pageActiveBuyers(String cursor, int pageSize) {
        return buyers.pageActiveBuyers(cursor, pageSize);
    }

    public List<Buyer> findByIds(Collection<Long> buyerIds) {
        return buyers.findBuyersByIds(buyerIds);
    }

    /** 一组购买主体各有多少家已生效的关联企业（不含本部）。没有的不在结果里。 */
    public Map<Long, Integer> countActiveMembers(Collection<Long> buyerIds) {
        return buyers.countActiveMembers(buyerIds);
    }
}
