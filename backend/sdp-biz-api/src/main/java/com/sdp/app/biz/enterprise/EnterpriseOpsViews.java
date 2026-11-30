package com.sdp.app.biz.enterprise;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.app.biz.enterprise.AdminEnterpriseViews.StatusActorCode;
import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.buyer.AffiliationBasis;
import com.sdp.enterprise.buyer.BuyerMember;
import com.sdp.enterprise.buyer.MemberRole;
import com.sdp.enterprise.buyer.MemberStatus;
import com.sdp.enterprise.ops.AffiliationView;
import com.sdp.enterprise.ops.EnterpriseOpsQueries;
import com.sdp.enterprise.ops.IngestQuota;
import com.sdp.enterprise.ops.IngestQuotaLimits;
import com.sdp.enterprise.ops.OperatorStatusAction;
import com.sdp.enterprise.ops.StatusChange;
import com.sdp.enterprise.status.DownstreamStatus;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorTransition;
import com.sdp.enterprise.status.StatusActorType;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 运营侧企业状态管理的接口收的和返回的内容（契约里 EnterpriseOps 开头的结构），和把模块里的对象转成它们的办法。
 *
 * <p>标识一律转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回。枚举直接用模块里的：
 * 模块里加了取值而契约没跟上，契约一致性测试会失败。
 *
 * <p>依据、原因在请求里只要求“有这个字段”（没有报 2002）；写的是空白的由模块按业务规则拒绝（3665），
 * 这样页面拿到的是“须写明依据”，不是笼统的“必填字段缺失”。
 */
final class EnterpriseOpsViews {

    /** 企业名称最长多少个字符，和企业档案里名称那一列一样。依据、说明的长度由模块管（超过 500 个字符报 2003）。 */
    private static final int MAX_NAME_LENGTH = 128;

    private EnterpriseOpsViews() {
    }

    /** 契约的 EnterpriseOpsStatus。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record OpsStatus(
            @Schema(requiredMode = RequiredMode.REQUIRED) SectorStatus sectorStatus,
            @Schema(requiredMode = RequiredMode.REQUIRED) int statusVersion,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime statusChangedAt,
            StatusActorCode pausedBy,
            OffsetDateTime exitRequestedAt,
            OffsetDateTime coolingOffEndsAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<OperatorStatusAction> availableActions,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean operatorPauseEnabled) {

        static OpsStatus of(DownstreamStatus status, List<OperatorStatusAction> actions, boolean pauseEnabled) {
            return new OpsStatus(status.status(), Math.toIntExact(status.statusVersion()),
                    EnterpriseTime.withOffset(status.statusChangedAt()), StatusActorCode.of(status.pausedBy()),
                    EnterpriseTime.withOffset(status.exitRequestedAt()),
                    EnterpriseTime.withOffset(status.coolingOffEndsAt()), actions, pauseEnabled);
        }
    }

    /** 契约的 EnterpriseOpsQuota。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record OpsQuota(
            @Schema(requiredMode = RequiredMode.REQUIRED) int ratePerMinute,
            @Schema(requiredMode = RequiredMode.REQUIRED) int batchMaxRows,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean rateCustomized,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean batchCustomized,
            @Schema(requiredMode = RequiredMode.REQUIRED) int defaultRatePerMinute,
            @Schema(requiredMode = RequiredMode.REQUIRED) int defaultBatchMaxRows,
            @Schema(requiredMode = RequiredMode.REQUIRED) int minRatePerMinute,
            @Schema(requiredMode = RequiredMode.REQUIRED) int maxRatePerMinute,
            @Schema(requiredMode = RequiredMode.REQUIRED) int minBatchMaxRows,
            @Schema(requiredMode = RequiredMode.REQUIRED) int maxBatchMaxRows,
            @Schema(requiredMode = RequiredMode.REQUIRED) int quotaVersion,
            OffsetDateTime updatedAt) {

        static OpsQuota of(IngestQuota quota) {
            return new OpsQuota(quota.ratePerMinute(), quota.batchMaxRows(), quota.rateCustomized(),
                    quota.batchCustomized(), quota.defaults().ratePerMinute(), quota.defaults().batchMaxRows(),
                    IngestQuotaLimits.RATE_PER_MINUTE_MIN, IngestQuotaLimits.RATE_PER_MINUTE_MAX,
                    IngestQuotaLimits.BATCH_MAX_ROWS_MIN, IngestQuotaLimits.BATCH_MAX_ROWS_MAX,
                    Math.toIntExact(quota.quotaVersion()), EnterpriseTime.withOffset(quota.updatedAt()));
        }
    }

    /** 契约的 EnterpriseOpsAffiliation。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record OpsAffiliation(
            @Schema(requiredMode = RequiredMode.REQUIRED) String memberId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String buyerName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseName,
            @Schema(requiredMode = RequiredMode.REQUIRED) MemberRole role,
            @Schema(requiredMode = RequiredMode.REQUIRED) AffiliationBasis basis,
            @Schema(requiredMode = RequiredMode.REQUIRED) MemberStatus status,
            String note,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime registeredAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean registeredBySelf,
            OffsetDateTime reviewedAt,
            OffsetDateTime endedAt,
            String endReason) {

        /**
         * @param viewerUserId 现在登录的人，用来算“是不是他登记的”
         */
        static OpsAffiliation of(AffiliationView view, long viewerUserId) {
            if (view == null) {
                return null;
            }
            BuyerMember member = view.member();
            return new OpsAffiliation(Long.toString(member.memberId()), Long.toString(member.buyerId()),
                    view.buyer() == null ? "" : view.buyer().name(), Long.toString(member.enterpriseId()),
                    view.enterprise() == null ? "" : view.enterprise().name(), member.role(), member.basis(),
                    member.status(), member.note(), EnterpriseTime.withOffset(member.registeredAt()),
                    member.registeredBy() == viewerUserId, EnterpriseTime.withOffset(member.reviewedAt()),
                    EnterpriseTime.withOffset(member.endedAt()), member.endReason());
        }
    }

    /** 契约的 EnterpriseOpsPanel。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record OpsPanel(
            @Schema(requiredMode = RequiredMode.REQUIRED) String enterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) OpsStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) OpsQuota quota,
            OpsAffiliation affiliation) {

        static OpsPanel of(EnterpriseOpsQueries.Panel panel, long viewerUserId) {
            return new OpsPanel(Long.toString(panel.enterprise().enterpriseId()), panel.enterprise().profile().name(),
                    OpsStatus.of(panel.enterprise().status(), panel.availableActions(), panel.operatorPauseEnabled()),
                    OpsQuota.of(panel.quota()), OpsAffiliation.of(panel.affiliation(), viewerUserId));
        }
    }

    /** 契约的 EnterpriseOpsStatusChange。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record OpsStatusChange(
            @Schema(requiredMode = RequiredMode.REQUIRED) int statusVersion,
            @Schema(requiredMode = RequiredMode.REQUIRED) SectorTransition transition,
            SectorStatus fromStatus,
            @Schema(requiredMode = RequiredMode.REQUIRED) SectorStatus toStatus,
            @Schema(requiredMode = RequiredMode.REQUIRED) StatusActorType actor,
            String actorUserId,
            String reason,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime occurredAt) {

        static OpsStatusChange of(StatusChange change) {
            return new OpsStatusChange(Math.toIntExact(change.statusVersion()), change.transition(),
                    change.fromStatus(), change.toStatus(), change.operatedBy(),
                    change.actorUserId() == null ? null : Long.toString(change.actorUserId()), change.reason(),
                    EnterpriseTime.withOffset(change.occurredAt()));
        }
    }

    /** 契约的 EnterpriseOpsStatusChangePage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record OpsStatusChangePage(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<OpsStatusChange> items,
            String nextCursor) {

        static OpsStatusChangePage of(KeysetPage<StatusChange> page) {
            return new OpsStatusChangePage(page.items().stream().map(OpsStatusChange::of).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 EnterpriseOpsStatusRequest。 */
    record OpsStatusRequest(@NotNull String reason) {
    }

    /** 契约的 EnterpriseOpsQuotaRequest。 */
    record OpsQuotaRequest(@NotNull Integer ratePerMinute, @NotNull Integer batchMaxRows, @NotNull String reason) {
    }

    /** 契约的 EnterpriseOpsAffiliationRequest。 */
    record OpsAffiliationRequest(@NotBlank @Size(max = MAX_NAME_LENGTH) String groupEnterpriseName,
            @NotNull AffiliationBasis basis, String note) {
    }

    /** 契约的 EnterpriseOpsAffiliateRequest。relation 是关联企业在购买主体里的角色。 */
    record OpsAffiliateRequest(@NotBlank @Size(max = MAX_NAME_LENGTH) String enterpriseName,
            @NotBlank String creditCode, @NotNull MemberRole relation, @NotNull AffiliationBasis basis,
            String note) {
    }

    /** 契约的 EnterpriseOpsAffiliationRejectRequest。 */
    record OpsAffiliationRejectRequest(@NotNull String reason) {
    }

    /** 契约的 EnterpriseOpsAffiliationRemoveRequest。 */
    record OpsAffiliationRemoveRequest(String reason) {
    }
}
