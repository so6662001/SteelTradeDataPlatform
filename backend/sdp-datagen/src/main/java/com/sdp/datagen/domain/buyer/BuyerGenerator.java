package com.sdp.datagen.domain.buyer;

import com.sdp.common.app.SdpDatabase;
import com.sdp.datagen.core.DomainGenerator;
import com.sdp.datagen.core.GenContext;
import com.sdp.datagen.core.GenIds;
import com.sdp.datagen.core.GenRandom;
import com.sdp.datagen.core.RowSink;
import com.sdp.datagen.core.TablePlan;
import com.sdp.datagen.core.TableSpec;
import com.sdp.datagen.domain.enterprise.EnterpriseGenerator;
import com.sdp.datagen.domain.enterprise.EnterpriseLayout;
import com.sdp.datagen.scale.ScaleProfile;
import com.sdp.enterprise.buyer.AffiliationBasis;
import com.sdp.enterprise.buyer.BuyerStatus;
import com.sdp.enterprise.buyer.BuyerType;
import com.sdp.enterprise.buyer.MemberRole;
import com.sdp.enterprise.buyer.MemberStatus;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 购买主体和集团归并。每家有上游身份的企业一个购买主体；一部分是集团，名下归并了关联贸易公司和关联钢厂。
 * 哪些是集团、谁归并在谁名下按 {@link EnterpriseLayout}，和企业的生成器用的是同一份。
 *
 * <p>造出来的是“归并走完以后”的样子，和企业模块的归并规则对得上：
 * <ul>
 *   <li>集团的购买主体类型是集团，版本号是 2（第一条归并生效时从单一企业变成集团，加了 1）；</li>
 *   <li>已归并的关联钢厂自己的购买主体是“已归并”，指向集团，版本号是 2；所以有效的购买主体数正好等于数据池数；</li>
 *   <li>一家企业只有一条归并关系；本部不归并到自己名下；集团的本部不被别人归并（集团不套集团）；</li>
 *   <li>登记人和复核人不是同一个人；已生效、复核不通过的都有复核人，已解除的另有解除人；</li>
 *   <li>一个集团名下最多 6 条关系加上分到它名下的关联钢厂，远不到 200 家的上限。</li>
 * </ul>
 */
public final class BuyerGenerator implements DomainGenerator {

    public static final TableSpec BUYER = TableSpec.of(SdpDatabase.BIZ, "buyer", "buyer_id", "buyer_type", "name",
            "principal_enterprise_id", "status", "merged_into_buyer_id", "version", "created_at", "updated_at");
    public static final TableSpec MEMBER = TableSpec.of(SdpDatabase.BIZ, "buyer_member", "member_id", "buyer_id",
            "enterprise_id", "member_role", "basis", "note", "status", "open_marker", "registered_by",
            "registered_at", "reviewed_by", "reviewed_at", "ended_by", "ended_at", "end_reason", "updated_at");

    /** 每个单元多少家上游企业。 */
    static final int UNIT_SIZE = 500;

    private static final String NOTE = "造数：集团归并关系";
    private static final String REJECT_REASON = "造数：证明材料不全";
    private static final String REMOVE_REASON = "造数：股权已转让";

    @Override
    public String name() {
        return "buyer";
    }

    @Override
    public String title() {
        return "购买主体和集团归并";
    }

    @Override
    public List<TableSpec> tables() {
        return List.of(BUYER, MEMBER);
    }

    @Override
    public List<TablePlan> plan(ScaleProfile profile) {
        EnterpriseLayout layout = EnterpriseLayout.of(profile, new GenRandom(0));
        return List.of(
                TablePlan.of(BUYER, layout.upstream(), "每家有上游身份的企业一个；有效的 " + layout.pools()
                        + " 个（等于数据池数），其中集团 " + layout.groups() + " 个（自定：数据池数的 20%）"),
                TablePlan.of(MEMBER, layout.traderMembers() + layout.mergedMills(),
                        "自定：每个集团 2 到 3 家已生效的关联贸易公司，少量待复核、已解除、复核不通过的，加上关联钢厂"));
    }

    @Override
    public int units(GenContext context) {
        return (EnterpriseLayout.of(context).upstream() + UNIT_SIZE - 1) / UNIT_SIZE;
    }

    @Override
    public void generate(GenContext context, int unit, RowSink sink) {
        EnterpriseLayout layout = EnterpriseLayout.of(context);
        int from = unit * UNIT_SIZE;
        int to = Math.min(layout.upstream(), from + UNIT_SIZE);
        List<Object[]> buyers = new ArrayList<>();
        List<Object[]> members = new ArrayList<>();
        for (int u = from; u < to; u++) {
            EnterpriseGenerator.Profile principal = EnterpriseGenerator.profile(context, layout, u);
            long buyerId = GenIds.buyerId(principal.enterpriseId());
            BuyerType type = BuyerType.SINGLE;
            BuyerStatus status = BuyerStatus.ACTIVE;
            Long mergedInto = null;
            long version = 1;
            LocalDateTime updatedAt = principal.joinedAt();

            if (layout.isGroupPrincipal(u)) {
                int g = u - layout.dual();
                type = BuyerType.GROUP;
                version = 2;
                updatedAt = null;
                for (int slot = 0; slot < EnterpriseLayout.GROUP_SLOTS; slot++) {
                    EnterpriseLayout.Slot relation = layout.slot(g, slot);
                    if (relation == null) {
                        continue;
                    }
                    long memberEnterpriseId = layout.pureDownstreamId(layout.pureDownstreamOfSlot(g, slot));
                    members.add(member(context, buyerId, memberEnterpriseId, MemberRole.AFFILIATED_TRADER,
                            relation.basis(), relation.status()));
                    if (relation.status() == MemberStatus.ACTIVE) {
                        updatedAt = earlier(updatedAt, reviewedAt(registeredAt(context, memberEnterpriseId)));
                    }
                }
                for (int mill = layout.pools(); mill < layout.upstream(); mill++) {
                    if (layout.groupOfMergedMill(mill) == g) {
                        updatedAt = earlier(updatedAt, reviewedAt(registeredAt(context, layout.upstreamId(mill))));
                    }
                }
            } else if (layout.isMergedMill(u)) {
                long groupBuyerId = GenIds.buyerId(
                        layout.upstreamId(layout.principalOfGroup(layout.groupOfMergedMill(u))));
                status = BuyerStatus.MERGED;
                mergedInto = groupBuyerId;
                version = 2;
                updatedAt = reviewedAt(registeredAt(context, principal.enterpriseId()));
                members.add(member(context, groupBuyerId, principal.enterpriseId(), MemberRole.AFFILIATED_MILL,
                        AffiliationBasis.EQUITY, MemberStatus.ACTIVE));
            }
            buyers.add(new Object[] {buyerId, type.name(), principal.name(), principal.enterpriseId(), status.name(),
                    mergedInto, version, principal.joinedAt(), updatedAt});
        }
        sink.write(BUYER, buyers);
        sink.write(MEMBER, members);
    }

    /** 购买主体从单一企业变成集团，是在名下第一条归并关系生效的那一刻。 */
    private static LocalDateTime earlier(LocalDateTime a, LocalDateTime b) {
        return a == null || b.isBefore(a) ? b : a;
    }

    /** 一条归并关系的行。一家企业只造一条关系，所以关系标识里的序号都是 0。 */
    private static Object[] member(GenContext context, long buyerId, long enterpriseId, MemberRole role,
            AffiliationBasis basis, MemberStatus status) {
        LocalDateTime registeredAt = registeredAt(context, enterpriseId);
        LocalDateTime reviewedAt = status == MemberStatus.PENDING_REVIEW ? null : reviewedAt(registeredAt);
        LocalDateTime endedAt = status == MemberStatus.REMOVED ? reviewedAt.plusDays(3) : null;
        LocalDateTime updatedAt = endedAt != null ? endedAt : reviewedAt != null ? reviewedAt : registeredAt;
        String endReason = switch (status) {
            case REJECTED -> REJECT_REASON;
            case REMOVED -> REMOVE_REASON;
            default -> null;
        };
        return new Object[] {GenIds.memberId(enterpriseId, 0), buyerId, enterpriseId, role.name(), basis.name(), NOTE,
                status.name(), status.open() ? 1 : null, GenIds.OPERATOR_A, registeredAt,
                reviewedAt == null ? null : GenIds.OPERATOR_B, reviewedAt,
                endedAt == null ? null : GenIds.OPERATOR_A, endedAt, endReason, updatedAt};
    }

    /** 登记时间：基准日期以前 20 到 29 天。所有企业（集团位置上的都不是刚入驻的）这时候都已经入驻了。 */
    private static LocalDateTime registeredAt(GenContext context, long enterpriseId) {
        GenRandom random = context.random();
        return context.asOfStart().minusDays(random.between("buyer.registeredAt", enterpriseId, 0, 20, 29))
                .plusHours(10).plusMinutes(random.below("buyer.registeredAt", enterpriseId, 1, 240));
    }

    private static LocalDateTime reviewedAt(LocalDateTime registeredAt) {
        return registeredAt.plusDays(1).plusHours(2);
    }
}
