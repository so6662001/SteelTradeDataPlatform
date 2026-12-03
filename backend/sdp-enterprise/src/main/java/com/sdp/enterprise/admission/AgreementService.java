package com.sdp.enterprise.admission;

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
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.admission.persistence.biz.JdbcAgreementStore;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 协议的在线确认（AUTH-14、DN-01）：企业管理员阅读现行版本以后主动确认，记下协议版本、确认人和时间。
 *
 * <p>确认人取登录的人，时间取服务器的时钟，都不接受传入。确认的必须是现行版本：页面上打开以后协议更新了，
 * 要重新阅读新版本再确认（3654）。同一家企业对同一个版本只有一条记录，重复确认返回原来那一条，不重复留痕。
 *
 * <p>现行版本是已经生效的版本里生效时间最晚的那个。协议更新以后，企业对新版本是“未确认”；
 * 已经通过准入的企业要不要强制重新确认，PRD 没有写，这里只如实给出确认情况。
 */
public class AgreementService {

    static final String OBJECT_AGREEMENT = "AGREEMENT_SIGNING";

    private static final int MAX_NAME_LENGTH = 64;

    private final JdbcAgreementStore agreements;
    private final OnboardingProgressService onboarding;
    private final IdGenerator ids;
    private final AuditLogger auditLogger;
    private final TransactionOperations bizTransaction;
    private final Clock clock;

    public AgreementService(JdbcAgreementStore agreements, OnboardingProgressService onboarding, IdGenerator ids,
            AuditLogger auditLogger, TransactionOperations bizTransaction, Clock clock) {
        this.agreements = agreements;
        this.onboarding = onboarding;
        this.ids = ids;
        this.auditLogger = auditLogger;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
    }

    /** 现行的协议和登录的人所在企业的确认情况。要有签署协议的权限（只有企业管理员有）。还没有发布报 3653。 */
    public AgreementStatus mine(AgreementType type) {
        CurrentUser admin = Permissions.require(Feature.DN_AGREEMENT_SIGN, AccessLevel.READ);
        AgreementVersion current = requireCurrent(type, EnterpriseTime.now(clock));
        return new AgreementStatus(current,
                agreements.findSigning(admin.enterpriseId(), type, current.version()).orElse(null));
    }

    /**
     * 企业管理员在线确认协议。
     *
     * @param version      页面上看到的版本号，必须是现行版本，不是报 3654
     * @param acknowledged 人有没有主动勾选“已阅读并同意”，没有报 3655
     */
    public AgreementStatus confirm(AgreementType type, String version, boolean acknowledged) {
        CurrentUser admin = Permissions.require(Feature.DN_AGREEMENT_SIGN, AccessLevel.OPERATE);
        long enterpriseId = admin.enterpriseId();
        if (!acknowledged) {
            throw new BizException(AdmissionErrorCode.AGREEMENT_NOT_ACKNOWLEDGED);
        }
        AgreementVersion current = requireCurrent(type, EnterpriseTime.now(clock));
        if (!current.version().equals(version)) {
            throw new BizException(AdmissionErrorCode.AGREEMENT_VERSION_OUTDATED);
        }
        Optional<AgreementSigning> existing = agreements.findSigning(enterpriseId, type, version);
        if (existing.isPresent()) {
            return new AgreementStatus(current, existing.get());
        }
        AuditEvent event = AuditEvent.of(AuditAction.AGREEMENT_CONFIRM)
                .object(OBJECT_AGREEMENT, type.name() + ":" + version)
                .summary("在线确认《" + type.label() + "》").build();
        AgreementSigning signing = auditLogger.call(event, op -> {
            DuplicateKeyException[] duplicate = new DuplicateKeyException[1];
            AgreementSigning created = bizTransaction.execute(tx -> {
                LocalDateTime now = EnterpriseTime.now(clock);
                AgreementSigning mine = new AgreementSigning(ids.nextId(), enterpriseId, type, version,
                        admin.userId(), nameOf(admin), now);
                try {
                    agreements.insertSigning(mine);
                } catch (DuplicateKeyException e) {
                    duplicate[0] = e;
                    tx.setRollbackOnly();
                    return null;
                }
                onboarding.markCompleted(enterpriseId, OnboardingStep.AGREEMENT);
                op.after(AuditValues.builder().put("协议", type.label()).put("协议版本", version)
                        .put("确认时间", now).build());
                return mine;
            });
            if (created != null) {
                return created;
            }
            // 同一时刻另一个请求已经确认了：以那一条为准。要等自己的事务结束以后再读——
            // 可重复读下事务里看到的是事务开始时的数据，读不到对方刚提交的那一行。
            return agreements.findSigning(enterpriseId, type, version).orElseThrow(() -> duplicate[0]);
        });
        return new AgreementStatus(current, signing);
    }

    /** 这家企业有没有确认这种协议的现行版本。协议还没有发布算没有确认。内部入口。 */
    public boolean currentConfirmed(long enterpriseId, AgreementType type) {
        return agreements.currentVersion(type, EnterpriseTime.now(clock))
                .flatMap(current -> agreements.findSigning(enterpriseId, type, current.version())).isPresent();
    }

    /** 这些企业里确认了这种协议现行版本的是哪几家。内部入口，一次最多 {@link JdbcAgreementStore#MAX_SIGNINGS} 家。 */
    public Set<Long> currentConfirmedAmong(Collection<Long> enterpriseIds, AgreementType type) {
        return agreements.currentVersion(type, EnterpriseTime.now(clock))
                .map(current -> agreements.confirmedAmong(enterpriseIds, type, current.version()))
                .orElse(Set.of());
    }

    /** 一家企业的全部签署记录，新签的在前，每条标出签的是不是现行版本。内部入口。 */
    public List<SigningView> signingsOf(long enterpriseId) {
        LocalDateTime now = EnterpriseTime.now(clock);
        Map<AgreementType, String> currentVersions = new EnumMap<>(AgreementType.class);
        for (AgreementType type : AgreementType.values()) {
            agreements.currentVersion(type, now).ifPresent(current -> currentVersions.put(type, current.version()));
        }
        return agreements.signingsOf(enterpriseId).stream().map(signing -> new SigningView(signing,
                signing.agreementVersion().equals(currentVersions.get(signing.agreementType())))).toList();
    }

    private AgreementVersion requireCurrent(AgreementType type, LocalDateTime now) {
        return agreements.currentVersion(type, now)
                .orElseThrow(() -> new BizException(AdmissionErrorCode.AGREEMENT_NOT_PUBLISHED));
    }

    /** 确认人的姓名；登录态里没有姓名的记账号。 */
    static String nameOf(CurrentUser user) {
        String name = user.userName() == null || user.userName().isBlank() ? user.account() : user.userName();
        if (name == null || name.isBlank()) {
            return Long.toString(user.userId());
        }
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    }
}
