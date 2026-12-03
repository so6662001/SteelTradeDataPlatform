package com.sdp.enterprise.qualification;

import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerMember;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 按购买主体和已生效的集团归并回答“谁和谁是一家”。待复核的关联企业不算成员。
 */
public final class BuyerGroupLookup implements QualificationGroupLookup {

    private static final int BATCH = JdbcBuyerStore.MAX_IDS;

    private final BuyerQueries buyers;

    public BuyerGroupLookup(BuyerQueries buyers) {
        this.buyers = buyers;
    }

    @Override
    public List<Long> membersWith(long enterpriseId) {
        Optional<Buyer> buyer = buyers.buyerOf(enterpriseId);
        if (buyer.isEmpty()) {
            return List.of(enterpriseId);
        }
        List<Long> members = buyers.enterpriseIdsOf(buyer.get().buyerId());
        return members.contains(enterpriseId) ? members : List.of(enterpriseId);
    }

    @Override
    public List<Long> membersOf(long buyerId) {
        return buyers.enterpriseIdsOf(buyerId);
    }

    /**
     * 一批企业（每 {@value JdbcBuyerStore#MAX_IDS} 家）两条查询：按企业标识查没结束的归并关系（走“企业、未结束标记”的唯一键），
     * 再按主键查归并到的那几个购买主体，取它们的本部企业。没有被归并的企业不用查购买主体。
     */
    @Override
    public Optional<Map<Long, Long>> principalsOf(Collection<Long> enterpriseIds) {
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(enterpriseIds));
        Map<Long, Long> principals = new LinkedHashMap<>();
        for (int from = 0; from < ids.size(); from += BATCH) {
            List<Long> batch = ids.subList(from, Math.min(ids.size(), from + BATCH));
            List<BuyerMember> affiliations = buyers.affiliationsOf(batch);
            Map<Long, Long> principalOfBuyer = new LinkedHashMap<>();
            List<Long> buyerIds = affiliations.stream().map(BuyerMember::buyerId).distinct().toList();
            for (int at = 0; at < buyerIds.size(); at += BATCH) {
                buyers.findByIds(buyerIds.subList(at, Math.min(buyerIds.size(), at + BATCH)))
                        .forEach(buyer -> principalOfBuyer.put(buyer.buyerId(), buyer.principalEnterpriseId()));
            }
            batch.forEach(enterpriseId -> principals.put(enterpriseId, enterpriseId));
            for (BuyerMember affiliation : affiliations) {
                Long principal = principalOfBuyer.get(affiliation.buyerId());
                if (principal != null) {
                    principals.put(affiliation.enterpriseId(), principal);
                }
            }
        }
        return Optional.of(principals);
    }
}
