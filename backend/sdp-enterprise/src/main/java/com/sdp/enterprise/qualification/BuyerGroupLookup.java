package com.sdp.enterprise.qualification;

import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerQueries;
import java.util.List;
import java.util.Optional;

/**
 * 按购买主体和已生效的集团归并回答“谁和谁是一家”。待复核的关联企业不算成员。
 */
public final class BuyerGroupLookup implements QualificationGroupLookup {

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
}
