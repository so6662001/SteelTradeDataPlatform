package com.sdp.enterprise.buyer;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseText;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 集团归并关系的登记、复核、解除。只落数据和约束：归并以后数据池、名额、可见范围怎么跟着变，是后面的任务按
 * {@link BuyerQueries} 的结果去做的。集团怎么归并业务方还没定（D-04），这里按 PRD 和原型已经写明的做。
 *
 * <p>约束：
 * <ul>
 *   <li>一家企业同一时间只能归并在一个购买主体下，待复核的也占着（3673）；</li>
 *   <li>购买主体的本部企业不能登记成它自己的关联企业（3674）；</li>
 *   <li>集团不套集团（3675）：名下有关联企业的本部不能再被归并，被归并（或者正在等复核）的企业名下也不能再登记关联企业；</li>
 *   <li>登记以后要另一个人复核，复核通过才生效（3677）。</li>
 * </ul>
 *
 * <p>并发：每次变更先把涉及的两家企业（被归并的企业、购买主体的本部企业）的档案行按企业标识从小到大锁住，
 * 之后的每一步判断都用加锁读，所以同一家企业、同一个购买主体上的变更是排着队来的，判断用的都是最新数据。
 *
 * <p>归并生效时，被归并企业自己的购买主体（它有上游身份时才有）变成“已归并”，不再算一家；解除以后恢复，标识不变。
 * 都要有“企业管理、名录管理”的操作权限，都留痕，被操作企业填被归并的那家关联企业。
 */
public class BuyerService {

    static final String OBJECT_BUYER_MEMBER = "BUYER_MEMBER";

    private final JdbcBuyerStore buyers;
    private final JdbcEnterpriseStore enterprises;
    private final IdGenerator ids;
    private final AuditLogger auditLogger;
    private final TransactionOperations bizTransaction;
    private final Clock clock;

    public BuyerService(JdbcBuyerStore buyers, JdbcEnterpriseStore enterprises, IdGenerator ids,
            AuditLogger auditLogger, TransactionOperations bizTransaction, Clock clock) {
        this.buyers = buyers;
        this.enterprises = enterprises;
        this.ids = ids;
        this.auditLogger = auditLogger;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
    }

    /**
     * 登记一家关联企业，状态是待复核。
     *
     * @param enterpriseId 关联企业；要在本板块有档案
     * @param note         说明；可以为 null
     */
    public BuyerMember registerAffiliate(long buyerId, long enterpriseId, MemberRole role, AffiliationBasis basis,
            String note) {
        CurrentUser operator = requireOperator();
        if (role == null || basis == null) {
            throw new IllegalArgumentException("角色和关联依据不能为空");
        }
        String noteText = EnterpriseText.optional(note);
        long principal = requireBuyer(buyerId).principalEnterpriseId();
        long memberId = ids.nextId();
        AuditEvent event = AuditEvent.of(AuditAction.BUYER_GROUPING_CHANGE).object(OBJECT_BUYER_MEMBER, memberId)
                .targetEnterprise(enterpriseId).summary("登记关联企业").build();
        return auditLogger.call(event, op -> bizTransaction.execute(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            if (!enterprises.lock(List.of(enterpriseId, principal)).contains(enterpriseId)) {
                throw new BizException(EnterpriseErrorCode.ENTERPRISE_NOT_FOUND);
            }
            Buyer buyer = requireActive(buyers.findBuyerForUpdate(buyerId));
            if (principal == enterpriseId) {
                throw new BizException(EnterpriseErrorCode.AFFILIATION_OF_PRINCIPAL);
            }
            if (buyers.findOpenMemberOfForUpdate(enterpriseId).isPresent()) {
                throw new BizException(EnterpriseErrorCode.AFFILIATION_ALREADY_OPEN);
            }
            Optional<Buyer> own = buyers.findBuyerByPrincipalForUpdate(enterpriseId);
            if (buyers.findOpenMemberOfForUpdate(principal).isPresent()
                    || own.isPresent() && openMembers(own.get().buyerId()) > 0) {
                throw new BizException(EnterpriseErrorCode.AFFILIATION_NESTED);
            }
            if (openMembers(buyer.buyerId()) >= BuyerQueries.MAX_MEMBERS) {
                throw new BizException(EnterpriseErrorCode.TOO_MANY_AFFILIATES);
            }
            BuyerMember member = new BuyerMember(memberId, buyerId, enterpriseId, role, basis, noteText,
                    MemberStatus.PENDING_REVIEW, operator.userId(), now, null, null, null, null, null);
            try {
                buyers.insertMember(member, now);
            } catch (DuplicateKeyException e) {
                throw new BizException(EnterpriseErrorCode.AFFILIATION_ALREADY_OPEN);
            }
            op.after(values(member));
            return member;
        }));
    }

    /** 复核通过：归并生效。复核人不能是登记人。 */
    public BuyerMember confirmAffiliate(long memberId) {
        CurrentUser reviewer = requireOperator();
        BuyerMember found = requireMember(memberId);
        long principal = requireBuyer(found.buyerId()).principalEnterpriseId();
        AuditEvent event = AuditEvent.of(AuditAction.BUYER_GROUPING_CHANGE).object(OBJECT_BUYER_MEMBER, memberId)
                .targetEnterprise(found.enterpriseId()).summary("复核通过关联企业登记，归并生效").build();
        return auditLogger.call(event, op -> bizTransaction.execute(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            enterprises.lock(List.of(found.enterpriseId(), principal));
            BuyerMember member = requirePendingForReview(memberId, reviewer);
            Buyer buyer = requireActive(buyers.findBuyerForUpdate(member.buyerId()));
            Optional<Buyer> own = buyers.findBuyerByPrincipalForUpdate(member.enterpriseId());
            if (own.isPresent()) {
                Buyer ownBuyer = own.get();
                if (openMembers(ownBuyer.buyerId()) > 0) {
                    throw new BizException(EnterpriseErrorCode.AFFILIATION_NESTED);
                }
                update(new Buyer(ownBuyer.buyerId(), ownBuyer.type(), ownBuyer.name(),
                        ownBuyer.principalEnterpriseId(), BuyerStatus.MERGED, buyer.buyerId(),
                        ownBuyer.version() + 1), ownBuyer.version(), now);
            }
            if (buyer.type() != BuyerType.GROUP) {
                update(new Buyer(buyer.buyerId(), BuyerType.GROUP, buyer.name(), buyer.principalEnterpriseId(),
                        buyer.status(), buyer.mergedIntoBuyerId(), buyer.version() + 1), buyer.version(), now);
            }
            BuyerMember next = new BuyerMember(member.memberId(), member.buyerId(), member.enterpriseId(),
                    member.role(), member.basis(), member.note(), MemberStatus.ACTIVE, member.registeredBy(),
                    member.registeredAt(), reviewer.userId(), now, null, null, null);
            update(next, MemberStatus.PENDING_REVIEW, now);
            op.before(values(member));
            op.after(values(next));
            return next;
        }));
    }

    /** 复核不通过。复核人不能是登记人（登记人要撤回自己的登记用 {@link #removeAffiliate}）。 */
    public BuyerMember rejectAffiliate(long memberId, String reason) {
        CurrentUser reviewer = requireOperator();
        BuyerMember found = requireMember(memberId);
        long principal = requireBuyer(found.buyerId()).principalEnterpriseId();
        String reasonText = EnterpriseText.optional(reason);
        AuditEvent.Builder event = AuditEvent.of(AuditAction.BUYER_GROUPING_CHANGE)
                .object(OBJECT_BUYER_MEMBER, memberId).targetEnterprise(found.enterpriseId())
                .summary("复核不通过关联企业登记");
        if (reasonText != null) {
            event.reason(reasonText);
        }
        return auditLogger.call(event.build(), op -> bizTransaction.execute(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            enterprises.lock(List.of(found.enterpriseId(), principal));
            BuyerMember member = requirePendingForReview(memberId, reviewer);
            BuyerMember next = new BuyerMember(member.memberId(), member.buyerId(), member.enterpriseId(),
                    member.role(), member.basis(), member.note(), MemberStatus.REJECTED, member.registeredBy(),
                    member.registeredAt(), reviewer.userId(), now, null, null, reasonText);
            update(next, MemberStatus.PENDING_REVIEW, now);
            op.before(values(member));
            op.after(values(next));
            return next;
        }));
    }

    /**
     * 解除一条归并关系；还在待复核的，就是撤回这条登记。
     * 解除已生效的归并以后，购买主体没有别的已生效关联企业了就变回单一企业；被归并企业自己的购买主体恢复。
     *
     * @param reason 依据；可以为 null
     */
    public BuyerMember removeAffiliate(long memberId, String reason) {
        CurrentUser operator = requireOperator();
        BuyerMember found = requireMember(memberId);
        long principal = requireBuyer(found.buyerId()).principalEnterpriseId();
        String reasonText = EnterpriseText.optional(reason);
        AuditEvent.Builder event = AuditEvent.of(AuditAction.BUYER_GROUPING_CHANGE)
                .object(OBJECT_BUYER_MEMBER, memberId).targetEnterprise(found.enterpriseId())
                .summary("解除关联企业的归并关系");
        if (reasonText != null) {
            event.reason(reasonText);
        }
        return auditLogger.call(event.build(), op -> bizTransaction.execute(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            enterprises.lock(List.of(found.enterpriseId(), principal));
            BuyerMember member = buyers.findMemberForUpdate(memberId)
                    .orElseThrow(() -> new BizException(EnterpriseErrorCode.AFFILIATION_NOT_FOUND));
            if (!member.status().open()) {
                throw new BizException(EnterpriseErrorCode.AFFILIATION_STATE_NOT_ALLOWED);
            }
            BuyerMember next = new BuyerMember(member.memberId(), member.buyerId(), member.enterpriseId(),
                    member.role(), member.basis(), member.note(), MemberStatus.REMOVED, member.registeredBy(),
                    member.registeredAt(), member.reviewedBy(), member.reviewedAt(), operator.userId(), now,
                    reasonText);
            update(next, member.status(), now);
            if (member.status() == MemberStatus.ACTIVE) {
                Buyer buyer = buyers.findBuyerForUpdate(member.buyerId()).orElse(null);
                if (buyer != null && buyer.type() == BuyerType.GROUP
                        && buyers.countMembersForUpdate(buyer.buyerId(), MemberStatus.ACTIVE) == 0) {
                    update(new Buyer(buyer.buyerId(), BuyerType.SINGLE, buyer.name(), buyer.principalEnterpriseId(),
                            buyer.status(), buyer.mergedIntoBuyerId(), buyer.version() + 1), buyer.version(), now);
                }
                Buyer ownBuyer = buyers.findBuyerByPrincipalForUpdate(member.enterpriseId()).orElse(null);
                if (ownBuyer != null && ownBuyer.status() == BuyerStatus.MERGED) {
                    update(new Buyer(ownBuyer.buyerId(), ownBuyer.type(), ownBuyer.name(),
                            ownBuyer.principalEnterpriseId(), BuyerStatus.ACTIVE, null, ownBuyer.version() + 1),
                            ownBuyer.version(), now);
                    buyerActivations.activated(ownBuyer.buyerId());
                }
            }
            op.before(values(member));
            op.after(values(next));
            return next;
        }));
    }

    private volatile BuyerActivations buyerActivations = BuyerActivations.NONE;

    /**
     * 装上“购买主体成为有效”的回调点（见 {@link BuyerActivationListener}）。不装就没有回调。
     * 这里发的是：解除一条已生效的归并以后，被归并企业自己的购买主体从“已归并”恢复成有效的。
     */
    public void setBuyerActivations(BuyerActivations buyerActivations) {
        this.buyerActivations = java.util.Objects.requireNonNull(buyerActivations);
    }

    private static CurrentUser requireOperator() {
        return Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
    }

    private BuyerMember requireMember(long memberId) {
        return buyers.findMember(memberId)
                .orElseThrow(() -> new BizException(EnterpriseErrorCode.AFFILIATION_NOT_FOUND));
    }

    private Buyer requireBuyer(long buyerId) {
        return buyers.findBuyer(buyerId).orElseThrow(() -> new BizException(EnterpriseErrorCode.BUYER_NOT_FOUND));
    }

    private BuyerMember requirePendingForReview(long memberId, CurrentUser reviewer) {
        BuyerMember member = buyers.findMemberForUpdate(memberId)
                .orElseThrow(() -> new BizException(EnterpriseErrorCode.AFFILIATION_NOT_FOUND));
        if (member.status() != MemberStatus.PENDING_REVIEW) {
            throw new BizException(EnterpriseErrorCode.AFFILIATION_STATE_NOT_ALLOWED);
        }
        if (member.registeredBy() == reviewer.userId()) {
            throw new BizException(EnterpriseErrorCode.AFFILIATION_REVIEW_BY_REGISTRANT);
        }
        return member;
    }

    private static Buyer requireActive(Optional<Buyer> found) {
        Buyer buyer = found.orElseThrow(() -> new BizException(EnterpriseErrorCode.BUYER_NOT_FOUND));
        if (buyer.status() != BuyerStatus.ACTIVE) {
            throw new BizException(EnterpriseErrorCode.BUYER_NOT_ACTIVE);
        }
        return buyer;
    }

    private int openMembers(long buyerId) {
        return buyers.countMembersForUpdate(buyerId, MemberStatus.ACTIVE)
                + buyers.countMembersForUpdate(buyerId, MemberStatus.PENDING_REVIEW);
    }

    private void update(Buyer next, long expectedVersion, LocalDateTime now) {
        if (!buyers.updateBuyer(next, expectedVersion, now)) {
            throw new BizException(EnterpriseErrorCode.AFFILIATION_STATE_NOT_ALLOWED);
        }
    }

    private void update(BuyerMember next, MemberStatus expected, LocalDateTime now) {
        if (!buyers.updateMember(next, expected, now)) {
            throw new BizException(EnterpriseErrorCode.AFFILIATION_STATE_NOT_ALLOWED);
        }
    }

    private static AuditValues values(BuyerMember member) {
        return AuditValues.builder().put("购买主体", member.buyerId()).put("角色", member.role())
                .put("关联依据", member.basis()).put("状态", member.status()).build();
    }
}
