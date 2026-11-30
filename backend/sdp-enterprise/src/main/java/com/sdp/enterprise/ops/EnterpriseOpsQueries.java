package com.sdp.enterprise.ops;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.error.BizException;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.DownstreamEnterprise;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseQueries;
import com.sdp.enterprise.admin.EnterpriseAdminQueries;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.ops.persistence.biz.JdbcStatusChangeStore;
import java.util.List;

/**
 * 运营后台看一家下游企业的状态管理、限流配额、关联企业，和它的板块状态变更记录。
 *
 * <p>每个方法都先检查“企业管理、名录管理”的查看权限。平台的人看一家企业的这些内容属于“动这家企业的数据”，
 * 和 {@link EnterpriseAdminQueries} 的详情一样留一条查询审计，被操作企业填这家企业；留痕写不进去就不给看。
 */
public class EnterpriseOpsQueries {

    /** 状态变更记录一页最多多少条。 */
    public static final int MAX_PAGE_SIZE = 100;

    /**
     * 一家下游企业在运营操作面板上的内容。
     *
     * @param enterprise           企业档案和板块状态
     * @param availableActions     运营现在能做的状态操作
     * @param operatorPauseEnabled “运营暂停板块服务”启用没有
     * @param quota                现在生效的限流配额
     * @param affiliation          没结束的关联关系（待复核或已生效）；没有为 null
     */
    public record Panel(DownstreamEnterprise enterprise, List<OperatorStatusAction> availableActions,
            boolean operatorPauseEnabled, IngestQuota quota, AffiliationView affiliation) {
    }

    private final EnterpriseQueries enterprises;
    private final BuyerQueries buyers;
    private final OperatorStatusService statuses;
    private final IngestQuotaReader quotas;
    private final JdbcStatusChangeStore changes;
    private final AuditLogger auditLogger;

    public EnterpriseOpsQueries(EnterpriseQueries enterprises, BuyerQueries buyers, OperatorStatusService statuses,
            IngestQuotaReader quotas, JdbcStatusChangeStore changes, AuditLogger auditLogger) {
        this.enterprises = enterprises;
        this.buyers = buyers;
        this.statuses = statuses;
        this.quotas = quotas;
        this.changes = changes;
        this.auditLogger = auditLogger;
    }

    /** 一家下游企业的操作面板。不是下游企业（没有档案，或者没有下游身份）报 3660。 */
    public Panel panel(long enterpriseId) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.READ);
        DownstreamEnterprise enterprise = requireDownstream(enterpriseId);
        auditLogger.record(AuditEvent.of(AuditAction.DATA_QUERY)
                .object(EnterpriseAdminQueries.OBJECT_ENTERPRISE, enterpriseId).targetEnterprise(enterpriseId)
                .summary("查看下游企业的状态管理、限流配额和关联企业").build());
        AffiliationView affiliation = buyers.openAffiliationOf(enterpriseId)
                .map(member -> new AffiliationView(member, buyers.find(member.buyerId()).orElse(null),
                        enterprise.profile()))
                .orElse(null);
        return new Panel(enterprise, statuses.availableActions(enterprise.status()),
                statuses.operatorPauseEnabled(), quotas.quotaOf(enterpriseId), affiliation);
    }

    /** 一家下游企业的板块状态变更记录，新的在前，键集翻页。 */
    public KeysetPage<StatusChange> statusChanges(long enterpriseId, String cursor, int pageSize) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.READ);
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("一页 1 到 " + MAX_PAGE_SIZE + " 条");
        }
        requireDownstream(enterpriseId);
        auditLogger.record(AuditEvent.of(AuditAction.DATA_QUERY)
                .object(EnterpriseAdminQueries.OBJECT_ENTERPRISE, enterpriseId).targetEnterprise(enterpriseId)
                .summary("查看下游企业的板块状态变更记录").build());
        return changes.page(enterpriseId, cursor, pageSize);
    }

    private DownstreamEnterprise requireDownstream(long enterpriseId) {
        return enterprises.findDownstream(enterpriseId)
                .orElseThrow(() -> new BizException(EnterpriseErrorCode.ENTERPRISE_NOT_FOUND));
    }
}
