package com.sdp.app.downstream.listing;

import com.sdp.enterprise.listing.TargetOverlapLookup;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;

/**
 * “只对指定厂家可见”选厂家时的大类重合提示问厂家资格：一个购买主体现在有效的资格大类（集团取各成员的并集）
 * 和本企业申报的经营大类有没有相同的。厂家看得到的就是它的资格大类，所以没有重合的厂家放进名单也看不到本企业。
 *
 * <p>这里只回答“有没有重合”，不把厂家的资格大类交出去。购买主体现在没有有效资格的，答没有重合。
 */
final class QualificationTargetOverlapLookup implements TargetOverlapLookup {

    private final ObjectProvider<QualificationScopeQueries> qualifications;

    QualificationTargetOverlapLookup(ObjectProvider<QualificationScopeQueries> qualifications) {
        this.qualifications = qualifications;
    }

    @Override
    public Map<Long, Boolean> overlaps(Collection<String> categoryCodes, Collection<Long> buyerIds) {
        Set<String> declared = Set.copyOf(categoryCodes);
        Map<Long, Boolean> overlaps = new LinkedHashMap<>();
        qualifications.getObject().categoryCodesOfBuyers(buyerIds).forEach((buyerId, qualified) ->
                overlaps.put(buyerId, qualified.stream().anyMatch(declared::contains)));
        return overlaps;
    }
}
