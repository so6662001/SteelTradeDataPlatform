package com.sdp.enterprise.admin;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.error.BizException;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.DownstreamEnterprise;
import com.sdp.enterprise.DownstreamEnterpriseFilter;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseProfile;
import com.sdp.enterprise.EnterpriseQueries;
import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerMember;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 平台运营后台“企业管理”页（PG-O02）基础部分用的查询：下游企业列表和详情、购买主体列表和详情。
 *
 * <p>每个方法都先检查“企业管理、名录管理”这个功能点的查看权限（PRD 01 第 3.4 节），和从哪个接口进来无关。
 * 平台的人看一家企业的详情属于“动这家企业的数据”，留一条查询审计，被操作企业填这家企业（购买主体填它的本部企业）；
 * 留痕写不进去就不给看。列表不逐次留痕。
 */
public class EnterpriseAdminQueries {

    /** 详情留痕时的对象类型。 */
    public static final String OBJECT_ENTERPRISE = "ENTERPRISE";
    public static final String OBJECT_BUYER = "BUYER";

    /** 列表里的一家下游企业。group 是它已生效归并到的购买主体，没有归并时为 null。 */
    public record EnterpriseItem(DownstreamEnterprise enterprise, Buyer group) {
    }

    /** 一家下游企业的详情。affiliation 是它没结束的归并关系（待复核或已生效），group 是对应的购买主体；没有时都为 null。 */
    public record EnterpriseDetail(DownstreamEnterprise enterprise, BuyerMember affiliation, Buyer group) {
    }

    /** 列表里的一个购买主体。enterpriseCount 是它下面的企业数：本部加已生效的关联企业。 */
    public record BuyerItem(Buyer buyer, int enterpriseCount) {
    }

    /** 购买主体下的一家关联企业和它的档案。 */
    public record BuyerMemberView(BuyerMember member, EnterpriseProfile profile) {
    }

    /** 一个购买主体的详情：本部企业，和没结束的关联企业（已生效的在前，待复核的在后）。 */
    public record BuyerDetail(Buyer buyer, EnterpriseProfile principal, List<BuyerMemberView> members) {
    }

    private final EnterpriseQueries enterprises;
    private final BuyerQueries buyers;
    private final JdbcEnterpriseStore profiles;
    private final AuditLogger auditLogger;

    public EnterpriseAdminQueries(EnterpriseQueries enterprises, BuyerQueries buyers, JdbcEnterpriseStore profiles,
            AuditLogger auditLogger) {
        this.enterprises = enterprises;
        this.buyers = buyers;
        this.profiles = profiles;
        this.auditLogger = auditLogger;
    }

    /** 下游企业列表的一页。一页可能不满，只要 nextCursor 不为空就还有下一页（见 {@link EnterpriseQueries}）。 */
    public KeysetPage<EnterpriseItem> pageEnterprises(DownstreamEnterpriseFilter filter, String cursor,
            int pageSize) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.READ);
        KeysetPage<DownstreamEnterprise> page = enterprises.pageDownstream(filter, cursor, pageSize);
        List<BuyerMember> affiliations = buyers
                .affiliationsOf(page.items().stream().map(DownstreamEnterprise::enterpriseId).toList());
        Map<Long, Long> buyerIdOf = affiliations.stream()
                .collect(Collectors.toMap(BuyerMember::enterpriseId, BuyerMember::buyerId));
        Map<Long, Buyer> groups = buyers.findByIds(Set.copyOf(buyerIdOf.values())).stream()
                .collect(Collectors.toMap(Buyer::buyerId, Function.identity()));
        List<EnterpriseItem> items = page.items().stream()
                .map(enterprise -> new EnterpriseItem(enterprise, groups.get(buyerIdOf.get(enterprise.enterpriseId()))))
                .toList();
        return new KeysetPage<>(items, page.nextCursor());
    }

    /** 一家下游企业的详情。不是下游企业（没有档案，或者没有下游身份）报 3660。 */
    public EnterpriseDetail enterpriseDetail(long enterpriseId) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.READ);
        DownstreamEnterprise enterprise = enterprises.findDownstream(enterpriseId)
                .orElseThrow(() -> new BizException(EnterpriseErrorCode.ENTERPRISE_NOT_FOUND));
        auditLogger.record(AuditEvent.of(AuditAction.DATA_QUERY).object(OBJECT_ENTERPRISE, enterpriseId)
                .targetEnterprise(enterpriseId).summary("查看下游企业的板块档案").build());
        Optional<BuyerMember> affiliation = buyers.openAffiliationOf(enterpriseId);
        Buyer group = affiliation.flatMap(member -> buyers.find(member.buyerId())).orElse(null);
        return new EnterpriseDetail(enterprise, affiliation.orElse(null), group);
    }

    /** 有效的购买主体列表的一页，新建的在前。 */
    public KeysetPage<BuyerItem> pageBuyers(String cursor, int pageSize) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.READ);
        if (pageSize < 1 || pageSize > EnterpriseQueries.MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("一页 1 到 " + EnterpriseQueries.MAX_PAGE_SIZE + " 个");
        }
        KeysetPage<Buyer> page = buyers.pageActiveBuyers(cursor, pageSize);
        Map<Long, Integer> affiliates = buyers
                .countActiveMembers(page.items().stream().map(Buyer::buyerId).toList());
        List<BuyerItem> items = page.items().stream()
                .map(buyer -> new BuyerItem(buyer, 1 + affiliates.getOrDefault(buyer.buyerId(), 0))).toList();
        return new KeysetPage<>(items, page.nextCursor());
    }

    /** 一个购买主体的详情。没有这个购买主体报 3670。 */
    public BuyerDetail buyerDetail(long buyerId) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.READ);
        Buyer buyer = buyers.find(buyerId).orElseThrow(() -> new BizException(EnterpriseErrorCode.BUYER_NOT_FOUND));
        auditLogger.record(AuditEvent.of(AuditAction.DATA_QUERY).object(OBJECT_BUYER, buyerId)
                .targetEnterprise(buyer.principalEnterpriseId()).summary("查看购买主体和它的集团归并关系").build());
        List<BuyerMember> members = buyers.membersOf(buyerId);
        Set<Long> enterpriseIds = new LinkedHashSet<>();
        enterpriseIds.add(buyer.principalEnterpriseId());
        members.forEach(member -> enterpriseIds.add(member.enterpriseId()));
        Map<Long, EnterpriseProfile> found = new HashMap<>();
        List<Long> ids = new ArrayList<>(enterpriseIds);
        for (int from = 0; from < ids.size(); from += JdbcEnterpriseStore.MAX_IDS) {
            profiles.findByIds(ids.subList(from, Math.min(ids.size(), from + JdbcEnterpriseStore.MAX_IDS)))
                    .forEach(profile -> found.put(profile.enterpriseId(), profile));
        }
        return new BuyerDetail(buyer, found.get(buyer.principalEnterpriseId()),
                members.stream().map(member -> new BuyerMemberView(member, found.get(member.enterpriseId()))).toList());
    }
}
