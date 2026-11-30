package com.sdp.enterprise.ops;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.error.BizException;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.EnterpriseQueries;
import com.sdp.enterprise.EnterpriseText;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.ops.persistence.biz.JdbcIngestQuotaStore;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;
import org.springframework.dao.DuplicateKeyException;

/**
 * 运营调整一家下游企业的限流配额（OP-03，PRD 08 第 7.5 节“限流：可按企业调整”）。
 *
 * <p>规则：
 * <ul>
 *   <li>要有“企业管理、名录管理”的操作权限；企业要是下游企业（3660）；</li>
 *   <li>必须写调整原因（3665）。PRD 没有要求复核，原型写的是“立即生效并留痕”，所以不加复核；</li>
 *   <li>两个值都要在 {@link IngestQuotaLimits} 的范围里，或者正好是平台默认值（3682）；</li>
 *   <li>填的值和此刻的平台默认值相同，这一项就记成“跟随默认值”，以后默认值变了它跟着变；</li>
 *   <li>和现在的完全一样报 3684，不留一条什么都没改的痕；</li>
 *   <li>带条件更新，两个人同时调整只有一个成功，另一个报 3683。</li>
 * </ul>
 *
 * <p>留痕用审计组件（{@link AuditAction#INGEST_QUOTA_CHANGE}），填被操作企业，记调整前后的取值和原因；
 * 不另建日志表。调整不发通知：PRD 08 第 8 节没有这个事件。
 */
public class IngestQuotaService {

    static final String OBJECT_INGEST_QUOTA = "ENTERPRISE_INGEST_QUOTA";

    private final JdbcIngestQuotaStore quotas;
    private final IngestQuotaReader reader;
    private final EnterpriseQueries enterprises;
    private final AuditLogger auditLogger;
    private final Clock clock;

    public IngestQuotaService(JdbcIngestQuotaStore quotas, IngestQuotaReader reader, EnterpriseQueries enterprises,
            AuditLogger auditLogger, Clock clock) {
        this.quotas = quotas;
        this.reader = reader;
        this.enterprises = enterprises;
        this.auditLogger = auditLogger;
        this.clock = clock;
    }

    /**
     * @param ratePerMinute 每分钟调用上限
     * @param batchMaxRows  单批最大行数
     * @param reason        调整原因，必填
     * @return 调整以后生效的配额
     */
    public IngestQuota adjust(long enterpriseId, int ratePerMinute, int batchMaxRows, String reason) {
        Permissions.require(Feature.OP_ENTERPRISES, AccessLevel.OPERATE);
        String reasonText = EnterpriseText.optional(reason);
        if (reasonText == null) {
            throw new BizException(EnterpriseErrorCode.OPERATOR_REASON_REQUIRED);
        }
        if (enterprises.findDownstream(enterpriseId).isEmpty()) {
            throw new BizException(EnterpriseErrorCode.ENTERPRISE_NOT_FOUND);
        }
        IngestQuotaDefaults defaults = reader.defaults();
        if (ratePerMinute != defaults.ratePerMinute() && !IngestQuotaLimits.rateAllowed(ratePerMinute)
                || batchMaxRows != defaults.batchMaxRows() && !IngestQuotaLimits.batchAllowed(batchMaxRows)) {
            throw new BizException(EnterpriseErrorCode.INGEST_QUOTA_OUT_OF_RANGE);
        }
        Integer rate = ratePerMinute == defaults.ratePerMinute() ? null : ratePerMinute;
        Integer batch = batchMaxRows == defaults.batchMaxRows() ? null : batchMaxRows;

        IngestQuotaOverride current = quotas.find(enterpriseId).orElse(null);
        Integer currentRate = current == null ? null : current.ratePerMinute();
        Integer currentBatch = current == null ? null : current.batchMaxRows();
        if (Objects.equals(rate, currentRate) && Objects.equals(batch, currentBatch)) {
            throw new BizException(EnterpriseErrorCode.INGEST_QUOTA_UNCHANGED);
        }

        AuditEvent event = AuditEvent.of(AuditAction.INGEST_QUOTA_CHANGE).object(OBJECT_INGEST_QUOTA, enterpriseId)
                .targetEnterprise(enterpriseId).summary("调整限流配额").reason(reasonText).build();
        return auditLogger.call(event, op -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            long version = current == null ? 1 : current.quotaVersion() + 1;
            IngestQuotaOverride next = new IngestQuotaOverride(enterpriseId, rate, batch, version, now);
            if (current == null) {
                try {
                    quotas.insert(next);
                } catch (DuplicateKeyException e) {
                    throw new BizException(EnterpriseErrorCode.INGEST_QUOTA_CONFLICT);
                }
            } else if (!quotas.update(next, current.quotaVersion())) {
                throw new BizException(EnterpriseErrorCode.INGEST_QUOTA_CONFLICT);
            }
            IngestQuota after = IngestQuota.of(enterpriseId, next, defaults);
            op.before(values(IngestQuota.of(enterpriseId, current, defaults)));
            op.after(values(after));
            return after;
        });
    }

    private static AuditValues values(IngestQuota quota) {
        // 配额是平台给企业定的接入配置，不是企业的经营数据，照原样记
        return AuditValues.builder()
                .platformParam("每分钟调用上限",
                        quota.ratePerMinute() + (quota.rateCustomized() ? "" : "（跟随平台默认值）"))
                .platformParam("单批最大行数",
                        quota.batchMaxRows() + (quota.batchCustomized() ? "" : "（跟随平台默认值）"))
                .put("配额版本号", quota.quotaVersion()).build();
    }
}
