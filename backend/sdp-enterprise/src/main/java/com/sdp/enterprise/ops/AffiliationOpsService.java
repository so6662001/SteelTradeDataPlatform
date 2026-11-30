package com.sdp.enterprise.ops;

import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseProfile;
import com.sdp.enterprise.EnterpriseQueries;
import com.sdp.enterprise.EnterpriseText;
import com.sdp.enterprise.buyer.AffiliationBasis;
import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerMember;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.buyer.BuyerService;
import com.sdp.enterprise.buyer.MemberRole;
import com.sdp.enterprise.buyer.MemberStatus;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import java.util.List;

/**
 * 运营维护关联企业（OP-01“关联企业维护”，AUTH-03，原型企业管理页的“关联企业维护”和“新增关联企业”）。
 *
 * <p>“关联企业”就是 T-M1-07 的集团归并关系：同一集团（同一实际控制人）的企业登记在一个购买主体下，
 * 购买时按一家算，名录里标注“关联企业”。关系本身的登记、复核、解除和它的全部约束、留痕都在 {@link BuyerService}，
 * 这里不重做，只补运营在页面上维护它所缺的：
 * <ul>
 *   <li>页面填的是企业名称和统一社会信用代码，这里把它们对到企业档案上（对不上报 3685、3686、3687）；</li>
 *   <li>复核不通过、解除已生效的关系必须写依据（3665）；撤回还没复核的登记可以不写。</li>
 * </ul>
 *
 * <p>关系变了以后数据池、订阅名额、可见范围、披露门槛里“关联企业合并计算”怎么跟着变，不在这里：
 * 那些由后面的任务按 {@link BuyerQueries} 的结果去算，这里只负责把关系维护准确。归并关系的变化不发通知
 * （PRD 08 第 8 节没有这个事件）。
 */
public class AffiliationOpsService {

    /** 按名称找集团本部时最多看几家同名的：多于一家就报“不止一家”，不用再多看。 */
    private static final int NAME_MATCH_LIMIT = 3;
    private static final int CREDIT_CODE_LENGTH = 18;

    private final BuyerService affiliations;
    private final BuyerQueries buyers;
    private final JdbcBuyerStore buyerStore;
    private final JdbcEnterpriseStore profiles;
    private final EnterpriseQueries enterprises;

    public AffiliationOpsService(BuyerService affiliations, BuyerQueries buyers, JdbcBuyerStore buyerStore,
            JdbcEnterpriseStore profiles, EnterpriseQueries enterprises) {
        this.affiliations = affiliations;
        this.buyers = buyers;
        this.buyerStore = buyerStore;
        this.profiles = profiles;
        this.enterprises = enterprises;
    }

    /**
     * 给一个购买主体新增关联企业（上游企业详情里的“新增关联企业”）。登记以后是待复核。
     *
     * @param enterpriseName 关联企业的营业执照全称，要和档案上的名称完全一样（3685）
     * @param creditCode     关联企业的统一社会信用代码；这家企业要已经在本板块建档（3660）
     */
    public AffiliationView registerUnderBuyer(long buyerId, String enterpriseName, String creditCode,
            MemberRole role, AffiliationBasis basis, String note) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
        String name = requireName(enterpriseName);
        String code = creditCode == null ? "" : creditCode.trim();
        if (code.length() != CREDIT_CODE_LENGTH) {
            throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT, "统一社会信用代码是 18 位");
        }
        Buyer buyer = buyers.find(buyerId).orElseThrow(() -> new BizException(EnterpriseErrorCode.BUYER_NOT_FOUND));
        EnterpriseProfile profile = profiles.findByCreditCode(code)
                .orElseThrow(() -> new BizException(EnterpriseErrorCode.ENTERPRISE_NOT_FOUND));
        if (!profile.name().equals(name)) {
            throw new BizException(EnterpriseErrorCode.AFFILIATE_NAME_MISMATCH);
        }
        BuyerMember member = affiliations.registerAffiliate(buyerId, profile.enterpriseId(), role, basis, note);
        return new AffiliationView(member, buyer, profile);
    }

    /**
     * 给一家下游企业登记关联关系（下游企业详情里的“登记关联关系”）：把它登记为它所属集团的关联贸易公司。
     * 登记以后是待复核。
     *
     * @param groupEnterpriseName 集团（厂家）本部企业的全称，要和档案上的名称完全一样。
     *                            找不到报 3686；有不止一家同名报 3687；那家企业没有上游身份、没有购买主体报 3671
     */
    public AffiliationView registerForEnterprise(long enterpriseId, String groupEnterpriseName,
            AffiliationBasis basis, String note) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
        String name = requireName(groupEnterpriseName);
        EnterpriseProfile profile = enterprises.findDownstream(enterpriseId)
                .orElseThrow(() -> new BizException(EnterpriseErrorCode.ENTERPRISE_NOT_FOUND)).profile();
        // 名称上有索引，按开头找出来的是按名称排的，完全相同的排在最前
        List<EnterpriseProfile> sameName = profiles.pageByNamePrefix(name, null, 0, NAME_MATCH_LIMIT).stream()
                .filter(found -> found.name().equals(name)).toList();
        if (sameName.isEmpty()) {
            throw new BizException(EnterpriseErrorCode.GROUP_ENTERPRISE_NOT_FOUND);
        }
        if (sameName.size() > 1) {
            throw new BizException(EnterpriseErrorCode.GROUP_ENTERPRISE_AMBIGUOUS);
        }
        Buyer buyer = buyerStore.findBuyerByPrincipal(sameName.get(0).enterpriseId())
                .orElseThrow(() -> new BizException(EnterpriseErrorCode.NOT_UPSTREAM_ENTERPRISE));
        BuyerMember member = affiliations.registerAffiliate(buyer.buyerId(), enterpriseId,
                MemberRole.AFFILIATED_TRADER, basis, note);
        return new AffiliationView(member, buyer, profile);
    }

    /** 复核通过，归并生效。复核人不能是登记人（3677）。 */
    public AffiliationView confirm(long memberId) {
        return view(affiliations.confirmAffiliate(memberId));
    }

    /** 复核不通过。必须写依据（3665）。 */
    public AffiliationView reject(long memberId, String reason) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
        if (EnterpriseText.optional(reason) == null) {
            throw new BizException(EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
        }
        return view(affiliations.rejectAffiliate(memberId, reason));
    }

    /**
     * 解除一条关联关系；还在待复核的，就是撤回这条登记。解除已生效的必须写依据（3665），撤回待复核的可以不写。
     */
    public AffiliationView remove(long memberId, String reason) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
        BuyerMember current = buyerStore.findMember(memberId)
                .orElseThrow(() -> new BizException(EnterpriseErrorCode.AFFILIATION_NOT_FOUND));
        if (current.status() == MemberStatus.ACTIVE && EnterpriseText.optional(reason) == null) {
            throw new BizException(EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
        }
        return view(affiliations.removeAffiliate(memberId, reason));
    }

    /** 给一条归并关系配上两头的名称。 */
    AffiliationView view(BuyerMember member) {
        return new AffiliationView(member, buyers.find(member.buyerId()).orElse(null),
                profiles.find(member.enterpriseId()).orElse(null));
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING, "企业名称不能为空");
        }
        return name.trim();
    }
}
