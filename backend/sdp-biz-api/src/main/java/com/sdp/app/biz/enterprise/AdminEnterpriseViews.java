package com.sdp.app.biz.enterprise;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseProfile;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.EnterpriseType;
import com.sdp.enterprise.IdentityType;
import com.sdp.enterprise.admin.EnterpriseAdminQueries;
import com.sdp.enterprise.buyer.AffiliationBasis;
import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerMember;
import com.sdp.enterprise.buyer.BuyerType;
import com.sdp.enterprise.buyer.MemberRole;
import com.sdp.enterprise.buyer.MemberStatus;
import com.sdp.enterprise.status.DownstreamStatus;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.StatusActorType;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 企业管理页接口返回的内容（契约里 Enterprise、Buyer 开头的结构），和把模块里的对象转成它们的办法。
 *
 * <p>标识一律转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回。统一社会信用代码只给掩码。
 * 契约里的取值和模块里的枚举不完全一样的三处（谁暂停的、在购买主体里的角色、归并关系的状态）单独有一个枚举，
 * 其余直接用模块里的枚举：模块里加了取值而契约没跟上，契约一致性测试会失败。
 */
final class AdminEnterpriseViews {

    private static final int MASK_KEEP = 4;

    private AdminEnterpriseViews() {
    }

    /** 契约的 EnterpriseStatusActor：只有企业管理员和运营能暂停。 */
    enum StatusActorCode {
        ENTERPRISE, OPERATOR;

        static StatusActorCode of(StatusActorType actor) {
            return actor == null ? null : valueOf(actor.name());
        }
    }

    /** 契约的 BuyerMemberRole：比模块里的角色多一个“集团本部”，本部不是一条归并关系。 */
    enum MemberRoleCode {
        PRINCIPAL, AFFILIATED_TRADER, AFFILIATED_MILL;

        static MemberRoleCode of(MemberRole role) {
            return valueOf(role.name());
        }
    }

    /** 契约的 BuyerMemberStatus：接口只给没结束的归并关系，所以只有这两种。 */
    enum MemberStatusCode {
        ACTIVE, PENDING_REVIEW;

        static MemberStatusCode of(MemberStatus status) {
            return valueOf(status.name());
        }
    }

    /** 契约的 EnterpriseGroupRef。 */
    record GroupRef(
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name) {

        static GroupRef of(Buyer buyer) {
            return buyer == null ? null : new GroupRef(Long.toString(buyer.buyerId()), buyer.name());
        }
    }

    /** 契约的 EnterpriseListItem。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record EnterpriseListItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) SectorStatus sectorStatus,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime statusChangedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime joinedAt,
            EnterpriseSource source,
            @Schema(requiredMode = RequiredMode.REQUIRED) EnterpriseType enterpriseType,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<IdentityType> identities,
            GroupRef group) {

        static EnterpriseListItem of(EnterpriseAdminQueries.EnterpriseItem item) {
            EnterpriseProfile profile = item.enterprise().profile();
            DownstreamStatus status = item.enterprise().status();
            return new EnterpriseListItem(Long.toString(profile.enterpriseId()), profile.name(), status.status(),
                    EnterpriseTime.withOffset(status.statusChangedAt()), EnterpriseTime.withOffset(profile.joinedAt()),
                    profile.source(), profile.enterpriseType(), List.copyOf(profile.identities()),
                    GroupRef.of(item.group()));
        }
    }

    /** 契约的 EnterpriseListPage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record EnterpriseListPage(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<EnterpriseListItem> items,
            String nextCursor) {

        static EnterpriseListPage of(KeysetPage<EnterpriseAdminQueries.EnterpriseItem> page) {
            return new EnterpriseListPage(page.items().stream().map(EnterpriseListItem::of).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 EnterpriseAffiliation。 */
    record Affiliation(
            @Schema(requiredMode = RequiredMode.REQUIRED) String memberId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerName,
            @Schema(requiredMode = RequiredMode.REQUIRED) MemberRoleCode role,
            @Schema(requiredMode = RequiredMode.REQUIRED) AffiliationBasis basis,
            @Schema(requiredMode = RequiredMode.REQUIRED) MemberStatusCode status,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime registeredAt) {

        static Affiliation of(BuyerMember member, Buyer group) {
            if (member == null || group == null) {
                return null;
            }
            return new Affiliation(Long.toString(member.memberId()), Long.toString(group.buyerId()), group.name(),
                    MemberRoleCode.of(member.role()), member.basis(), MemberStatusCode.of(member.status()),
                    EnterpriseTime.withOffset(member.registeredAt()));
        }
    }

    /** 契约的 EnterpriseDetail。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record EnterpriseDetail(
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) String creditCodeMasked,
            @Schema(requiredMode = RequiredMode.REQUIRED) SectorStatus sectorStatus,
            @Schema(requiredMode = RequiredMode.REQUIRED) int statusVersion,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime statusChangedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean uploadAccepted,
            StatusActorCode pausedBy,
            OffsetDateTime exitRequestedAt,
            OffsetDateTime coolingOffEndsAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime joinedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime certifiedAt,
            EnterpriseSource source,
            @Schema(requiredMode = RequiredMode.REQUIRED) EnterpriseType enterpriseType,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<IdentityType> identities,
            Affiliation affiliation) {

        static EnterpriseDetail of(EnterpriseAdminQueries.EnterpriseDetail detail) {
            EnterpriseProfile profile = detail.enterprise().profile();
            DownstreamStatus status = detail.enterprise().status();
            return new EnterpriseDetail(Long.toString(profile.enterpriseId()), profile.name(),
                    maskCreditCode(profile.creditCode()), status.status(), Math.toIntExact(status.statusVersion()),
                    EnterpriseTime.withOffset(status.statusChangedAt()), status.status().uploadAccepted(),
                    StatusActorCode.of(status.pausedBy()), EnterpriseTime.withOffset(status.exitRequestedAt()),
                    EnterpriseTime.withOffset(status.coolingOffEndsAt()), EnterpriseTime.withOffset(profile.joinedAt()),
                    EnterpriseTime.withOffset(profile.certifiedAt()), profile.source(), profile.enterpriseType(),
                    List.copyOf(profile.identities()), Affiliation.of(detail.affiliation(), detail.group()));
        }
    }

    /** 契约的 BuyerListItem。 */
    record BuyerListItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) BuyerType buyerType,
            @Schema(requiredMode = RequiredMode.REQUIRED) String principalEnterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) int enterpriseCount) {

        static BuyerListItem of(EnterpriseAdminQueries.BuyerItem item) {
            Buyer buyer = item.buyer();
            return new BuyerListItem(Long.toString(buyer.buyerId()), buyer.name(), buyer.type(),
                    Long.toString(buyer.principalEnterpriseId()), item.enterpriseCount());
        }
    }

    /** 契约的 BuyerListPage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record BuyerListPage(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<BuyerListItem> items,
            String nextCursor) {

        static BuyerListPage of(KeysetPage<EnterpriseAdminQueries.BuyerItem> page) {
            return new BuyerListPage(page.items().stream().map(BuyerListItem::of).toList(), page.nextCursor());
        }
    }

    /** 契约的 BuyerMember。本部企业没有归并关系的标识、依据和登记时间。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record BuyerMemberItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) MemberRoleCode role,
            @Schema(requiredMode = RequiredMode.REQUIRED) MemberStatusCode status,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<IdentityType> identities,
            String memberId,
            AffiliationBasis basis,
            OffsetDateTime registeredAt) {
    }

    /** 契约的 BuyerDetail。 */
    record BuyerDetail(
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) BuyerType buyerType,
            @Schema(requiredMode = RequiredMode.REQUIRED) String principalEnterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) int enterpriseCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<BuyerMemberItem> members) {

        static BuyerDetail of(EnterpriseAdminQueries.BuyerDetail detail) {
            Buyer buyer = detail.buyer();
            EnterpriseProfile principal = detail.principal();
            List<BuyerMemberItem> members = new ArrayList<>();
            members.add(new BuyerMemberItem(Long.toString(buyer.principalEnterpriseId()),
                    principal == null ? buyer.name() : principal.name(), MemberRoleCode.PRINCIPAL,
                    MemberStatusCode.ACTIVE, identitiesOf(principal), null, null, null));
            int active = 1;
            for (EnterpriseAdminQueries.BuyerMemberView view : detail.members()) {
                BuyerMember member = view.member();
                EnterpriseProfile profile = view.profile();
                members.add(new BuyerMemberItem(Long.toString(member.enterpriseId()),
                        profile == null ? "" : profile.name(), MemberRoleCode.of(member.role()),
                        MemberStatusCode.of(member.status()), identitiesOf(profile),
                        Long.toString(member.memberId()), member.basis(),
                        EnterpriseTime.withOffset(member.registeredAt())));
                if (member.status() == MemberStatus.ACTIVE) {
                    active++;
                }
            }
            return new BuyerDetail(Long.toString(buyer.buyerId()), buyer.name(), buyer.type(),
                    Long.toString(buyer.principalEnterpriseId()), active, List.copyOf(members));
        }
    }

    private static List<IdentityType> identitiesOf(EnterpriseProfile profile) {
        return profile == null ? List.of() : List.copyOf(profile.identities());
    }

    /** 只留前 4 位和后 4 位；不到 9 位的整个盖住。 */
    static String maskCreditCode(String creditCode) {
        if (creditCode == null) {
            return "";
        }
        int length = creditCode.length();
        if (length <= 2 * MASK_KEEP) {
            return "*".repeat(length);
        }
        return creditCode.substring(0, MASK_KEEP) + "*".repeat(length - 2 * MASK_KEEP)
                + creditCode.substring(length - MASK_KEEP);
    }
}
