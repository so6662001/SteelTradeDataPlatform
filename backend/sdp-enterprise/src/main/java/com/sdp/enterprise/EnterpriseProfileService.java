package com.sdp.enterprise;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditOperation;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerActivations;
import com.sdp.enterprise.buyer.BuyerMember;
import com.sdp.enterprise.buyer.BuyerStatus;
import com.sdp.enterprise.buyer.BuyerType;
import com.sdp.enterprise.buyer.MemberStatus;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.ports.certification.EnterpriseCertification;
import com.sdp.ports.certification.EnterpriseCertificationPort;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 企业板块档案：建档、身份类型、企业类型，以及和货袋子企业认证的同步。
 *
 * <p>身份类型以这里为准的范围〔开发设计〕：一家企业在本板块有没有上游、下游身份由本板块认定（INT-02），认定的结果记在档案上，
 * 购买主体、板块状态都跟着它建。登录的人能进哪一端这一批仍然由身份端口决定（T-M0-05 的登录和权限判断没有改）；
 * 两边不一致时怎么收口见 backend/README.md 的“企业与购买主体”一节。
 *
 * <p>企业名称、统一社会信用代码不在本板块维护，建档时从企业认证端口带过来，之后用 {@link #refreshFromCertification} 同步。
 */
public class EnterpriseProfileService {

    static final String OBJECT_ENTERPRISE = "ENTERPRISE";

    private final JdbcEnterpriseStore enterprises;
    private final JdbcBuyerStore buyers;
    private final IdGenerator ids;
    private final AuditLogger auditLogger;
    private final TransactionOperations bizTransaction;
    private final Supplier<Optional<EnterpriseCertificationPort>> certification;
    private final Clock clock;

    public EnterpriseProfileService(JdbcEnterpriseStore enterprises, JdbcBuyerStore buyers, IdGenerator ids,
            AuditLogger auditLogger, TransactionOperations bizTransaction,
            Supplier<Optional<EnterpriseCertificationPort>> certification, Clock clock) {
        this.enterprises = enterprises;
        this.buyers = buyers;
        this.ids = ids;
        this.auditLogger = auditLogger;
        this.bizTransaction = bizTransaction;
        this.certification = certification;
        this.clock = clock;
    }

    public Optional<EnterpriseProfile> find(long enterpriseId) {
        return enterprises.find(enterpriseId);
    }

    /**
     * 这些企业叫什么：企业标识到名称，没有档案的不在结果里。只给显示用（例如品牌登记在哪家企业名下），
     * 不检查权限，调用的一方负责只让可以看的人看。问多少家都可以，里面按 {@link JdbcEnterpriseStore#MAX_IDS} 家一批按主键取。
     */
    public Map<Long, String> namesOf(Collection<Long> enterpriseIds) {
        List<Long> ids = enterpriseIds.stream().filter(Objects::nonNull).distinct().toList();
        Map<Long, String> names = new HashMap<>();
        for (int from = 0; from < ids.size(); from += JdbcEnterpriseStore.MAX_IDS) {
            List<Long> batch = ids.subList(from, Math.min(ids.size(), from + JdbcEnterpriseStore.MAX_IDS));
            enterprises.findByIds(batch).forEach(profile -> names.put(profile.enterpriseId(), profile.name()));
        }
        return names;
    }

    /** 没有档案报 3660。 */
    public EnterpriseProfile require(long enterpriseId) {
        return find(enterpriseId).orElseThrow(() -> new BizException(EnterpriseErrorCode.ENTERPRISE_NOT_FOUND));
    }

    public Optional<EnterpriseProfile> findByCreditCode(String creditCode) {
        return enterprises.findByCreditCode(creditCode);
    }

    /**
     * 这家企业取得上游身份：没有档案就建，有了就加上上游身份；同时建一个以它为本部的购买主体。已经有了再调用没有变化。
     *
     * <p>内部入口：由认定身份、审核资格的流程在通过以后调用，权限由调用的流程负责；这里不看当前登录的人有什么权限，
     * 只把他记成操作主体。企业必须已经通过货袋子的企业认证，没有通过报 3281。
     *
     * @param source 入驻来源；不知道传 null。企业已经有档案时不改原来的来源
     */
    public EnterpriseProfile grantUpstreamIdentity(long enterpriseId, EnterpriseSource source) {
        EnterpriseCertification cert = requireCertified(enterpriseId);
        AuditEvent event = AuditEvent.of(AuditAction.ENTERPRISE_PROFILE_CHANGE)
                .object(OBJECT_ENTERPRISE, enterpriseId).targetEnterprise(enterpriseId)
                .summary("企业取得上游身份").build();
        return auditLogger.call(event, op -> bizTransaction.execute(tx -> {
            LocalDateTime now = now();
            Optional<EnterpriseProfile> before = enterprises.find(enterpriseId);
            EnterpriseProfile after = ensureIdentityInTransaction(cert, IdentityType.UPSTREAM, source, now);
            op.before(identityValues(before.orElse(null)));
            op.after(identityValues(after));
            return after;
        }));
    }

    /**
     * 在已经开着的业务库事务里，保证这家企业有档案、有这种身份；是上游身份的还保证有购买主体。
     * 给本模块里要和别的修改放在同一个事务的地方用（准入通过时建档和建板块状态要一起成、一起不成），不单独留痕。
     *
     * @param cert 已经核对过是“认证通过”的认证结果
     */
    public EnterpriseProfile ensureIdentityInTransaction(EnterpriseCertification cert, IdentityType identity,
            EnterpriseSource source, LocalDateTime now) {
        long enterpriseId = cert.enterpriseId();
        // 加锁读：看到最新的档案，并且和这家企业归并关系的变更排着队来（建购买主体时要看它是不是已经被归并）
        EnterpriseProfile profile = enterprises.findForUpdate(enterpriseId).orElse(null);
        if (profile == null) {
            profile = new EnterpriseProfile(enterpriseId, cert.enterpriseName(), cert.unifiedSocialCreditCode(),
                    identity == IdentityType.UPSTREAM, identity == IdentityType.DOWNSTREAM,
                    EnterpriseType.UNDETERMINED, source, now, certifiedAt(cert), now, 1);
            insert(profile, now);
        } else if (!profile.has(identity)) {
            EnterpriseProfile next = new EnterpriseProfile(enterpriseId, profile.name(), profile.creditCode(),
                    profile.upstream() || identity == IdentityType.UPSTREAM,
                    profile.downstream() || identity == IdentityType.DOWNSTREAM, profile.enterpriseType(),
                    profile.source() == null ? source : profile.source(), profile.joinedAt(), profile.certifiedAt(),
                    profile.certSyncedAt(), profile.profileVersion() + 1);
            update(next, profile.profileVersion(), now);
            profile = next;
        }
        if (identity == IdentityType.UPSTREAM) {
            ensureBuyer(profile, now);
        }
        return profile;
    }

    /**
     * 运营认定企业类型。要有“企业管理、名录管理”的操作权限。
     *
     * <p>这里只改档案上的企业类型：认定为生产厂家以后的厂家资格审核、认定为关联贸易公司以后的集团归并，各走各的流程。
     */
    public EnterpriseProfile setEnterpriseType(long enterpriseId, EnterpriseType type) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
        if (type == null) {
            throw new IllegalArgumentException("企业类型不能为空");
        }
        AuditEvent event = AuditEvent.of(AuditAction.ENTERPRISE_PROFILE_CHANGE)
                .object(OBJECT_ENTERPRISE, enterpriseId).targetEnterprise(enterpriseId)
                .summary("认定企业类型").build();
        return auditLogger.call(event, op -> bizTransaction.execute(tx -> {
            EnterpriseProfile profile = require(enterpriseId);
            op.before(AuditValues.builder().put("企业类型", profile.enterpriseType()).build());
            op.after(AuditValues.builder().put("企业类型", type).build());
            if (profile.enterpriseType() == type) {
                return profile;
            }
            EnterpriseProfile next = new EnterpriseProfile(enterpriseId, profile.name(), profile.creditCode(),
                    profile.upstream(), profile.downstream(), type, profile.source(), profile.joinedAt(),
                    profile.certifiedAt(), profile.certSyncedAt(), profile.profileVersion() + 1);
            update(next, profile.profileVersion(), now());
            return next;
        }));
    }

    /**
     * 从货袋子的企业认证取回企业名称和统一社会信用代码，更新到档案（和购买主体的名称）上。
     * 内部入口：给同步任务和要先核对认证的流程用。认证失效了不改档案、不改板块状态，报 3281，由调用的流程决定怎么办。
     *
     * @return 同步以后的档案
     */
    public EnterpriseProfile refreshFromCertification(long enterpriseId) {
        EnterpriseCertification cert = requireCertified(enterpriseId);
        EnterpriseProfile current = require(enterpriseId);
        boolean changed = !current.name().equals(cert.enterpriseName())
                || !current.creditCode().equals(cert.unifiedSocialCreditCode());
        if (!changed) {
            return bizTransaction.execute(tx -> applyCertification(cert, null));
        }
        // 名称和信用代码本身不写进审计，只记是哪一项变了
        AuditEvent event = AuditEvent.of(AuditAction.ENTERPRISE_PROFILE_CHANGE)
                .object(OBJECT_ENTERPRISE, enterpriseId).targetEnterprise(enterpriseId)
                .summary("从货袋子的企业认证同步企业名称、统一社会信用代码").build();
        return auditLogger.call(event, op -> bizTransaction.execute(tx -> applyCertification(cert, op)));
    }

    private EnterpriseProfile applyCertification(EnterpriseCertification cert, AuditOperation op) {
        LocalDateTime now = now();
        EnterpriseProfile profile = require(cert.enterpriseId());
        boolean nameChanged = !profile.name().equals(cert.enterpriseName());
        boolean codeChanged = !profile.creditCode().equals(cert.unifiedSocialCreditCode());
        EnterpriseProfile next = new EnterpriseProfile(profile.enterpriseId(), cert.enterpriseName(),
                cert.unifiedSocialCreditCode(), profile.upstream(), profile.downstream(), profile.enterpriseType(),
                profile.source(), profile.joinedAt(), certifiedAt(cert), now, profile.profileVersion() + 1);
        update(next, profile.profileVersion(), now);
        if (nameChanged) {
            buyers.findBuyerByPrincipalForUpdate(profile.enterpriseId()).ifPresent(buyer -> {
                Buyer renamed = new Buyer(buyer.buyerId(), buyer.type(), next.name(), buyer.principalEnterpriseId(),
                        buyer.status(), buyer.mergedIntoBuyerId(), buyer.version() + 1);
                if (!buyers.updateBuyer(renamed, buyer.version(), now)) {
                    throw new BizException(EnterpriseErrorCode.ENTERPRISE_PROFILE_CONFLICT);
                }
            });
        }
        if (op != null) {
            op.after(AuditValues.builder().put("企业名称有变化", nameChanged)
                    .put("统一社会信用代码有变化", codeChanged).build());
        }
        return next;
    }

    private void ensureBuyer(EnterpriseProfile profile, LocalDateTime now) {
        if (buyers.findBuyerByPrincipalForUpdate(profile.enterpriseId()).isPresent()) {
            return;
        }
        // 这家企业已经作为关联企业归并在一个集团下面了：它自己的购买主体一建出来就是“已归并”，不多算一家
        Optional<BuyerMember> merged = buyers.findOpenMemberOfForUpdate(profile.enterpriseId())
                .filter(member -> member.status() == MemberStatus.ACTIVE);
        Buyer buyer = new Buyer(ids.nextId(), BuyerType.SINGLE, profile.name(), profile.enterpriseId(),
                merged.isPresent() ? BuyerStatus.MERGED : BuyerStatus.ACTIVE,
                merged.map(BuyerMember::buyerId).orElse(null), 1);
        try {
            buyers.insertBuyer(buyer, now);
        } catch (DuplicateKeyException e) {
            throw new BizException(EnterpriseErrorCode.ENTERPRISE_PROFILE_CONFLICT);
        }
        if (buyer.status() == BuyerStatus.ACTIVE) {
            buyerActivations.activated(buyer.buyerId());
        }
    }

    private volatile BuyerActivations buyerActivations = BuyerActivations.NONE;

    /**
     * 装上“购买主体成为有效”的回调点（见 {@link com.sdp.enterprise.buyer.BuyerActivationListener}）。不装就没有回调。
     * 这里发的是：企业第一次有了上游身份、新建出来的购买主体一建就是有效的（建出来就是“已归并”的不发）。
     */
    public void setBuyerActivations(BuyerActivations buyerActivations) {
        this.buyerActivations = Objects.requireNonNull(buyerActivations);
    }

    private void insert(EnterpriseProfile profile, LocalDateTime now) {
        try {
            enterprises.insert(profile, now);
        } catch (DuplicateKeyException e) {
            // 主键撞了是别的操作刚给这家企业建了档；不是主键撞的，就是信用代码已经在另一家企业的档案上。
            // 这里要加锁读：普通的查询看不到别的事务刚提交的那一行
            if (enterprises.findForUpdate(profile.enterpriseId()).isPresent()) {
                throw new BizException(EnterpriseErrorCode.ENTERPRISE_PROFILE_CONFLICT);
            }
            throw new BizException(EnterpriseErrorCode.CREDIT_CODE_OCCUPIED);
        }
    }

    private void update(EnterpriseProfile next, long expectedVersion, LocalDateTime now) {
        try {
            if (!enterprises.update(next, expectedVersion, now)) {
                throw new BizException(EnterpriseErrorCode.ENTERPRISE_PROFILE_CONFLICT);
            }
        } catch (DuplicateKeyException e) {
            throw new BizException(EnterpriseErrorCode.CREDIT_CODE_OCCUPIED);
        }
    }

    /** 企业必须已经通过货袋子的企业认证：没接端口报 5660，没通过报 3281。 */
    public EnterpriseCertification requireCertified(long enterpriseId) {
        EnterpriseCertificationPort port = certification.get()
                .orElseThrow(() -> new BizException(EnterpriseErrorCode.CERTIFICATION_NOT_CONNECTED));
        return port.requireCertified(enterpriseId);
    }

    private static AuditValues identityValues(EnterpriseProfile profile) {
        if (profile == null) {
            return AuditValues.none();
        }
        return AuditValues.builder().put("上游身份", profile.upstream()).put("下游身份", profile.downstream())
                .put("企业类型", profile.enterpriseType()).build();
    }

    private static LocalDateTime certifiedAt(EnterpriseCertification cert) {
        return LocalDateTime.ofInstant(cert.certifiedAt(), EnterpriseTime.ZONE).truncatedTo(ChronoUnit.MILLIS);
    }

    private LocalDateTime now() {
        return EnterpriseTime.now(clock);
    }
}
