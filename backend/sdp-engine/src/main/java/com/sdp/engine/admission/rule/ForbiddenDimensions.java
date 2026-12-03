package com.sdp.engine.admission.rule;

import com.sdp.engine.admission.QueryRejectReason;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * 明文规定不提供的维度（PRD 08 第 1.4 节）：企业（PV-20）、带动属性（PV-68、PV-104）、上传粒度（PV-60）。
 * 作行、列、筛选、分组都不行。
 *
 * <p>拦不拦得住不靠这张清单：{@link com.sdp.engine.admission.QueryDim} 以外的编码本来就一律拒绝。
 * 这里只是让这三类有各自的拒绝原因，并且保证以后谁往 QueryDim 里加了这样的编码，测试会红。
 */
public final class ForbiddenDimensions {

    /** 带动属性：是否协议户、是否达标、接入状态、邀请批次、协议年度、是否无库存经营。 */
    private static final Set<String> DRIVE_ATTRIBUTES = Set.of(
            "AGREEMENT_HOLDER", "IS_AGREEMENT_HOLDER", "AGREEMENT", "DRIVE_RELATION",
            "TARGET_MET", "IS_TARGET_MET", "COMPLIANT", "QUALIFIED",
            "ACCESS_STATUS", "ONBOARD_STATUS", "CONNECT_STATUS",
            "INVITE_BATCH", "INVITATION_BATCH",
            "AGREEMENT_YEAR",
            "NO_STOCK", "NO_INVENTORY", "IS_NO_STOCK", "NO_STOCK_OPERATION");

    private static final Set<String> UPLOAD_GRANULARITY = Set.of(
            "UPLOAD_GRANULARITY", "UPLOAD_MODE", "SOURCE_GRANULARITY", "GRANULARITY");

    private static final Set<String> ENTERPRISE_WORDS = Set.of(
            "ENTERPRISE", "COMPANY", "DEALER", "DISTRIBUTOR", "TENANT", "ORG", "MEMBER", "SUPPLIER", "CUSTOMER");

    private ForbiddenDimensions() {
    }

    /** 这个编码是不是明文规定不提供的维度；是的话给出原因。 */
    public static Optional<QueryRejectReason> reasonFor(String code) {
        if (code == null) {
            return Optional.empty();
        }
        String upper = code.trim().toUpperCase(Locale.ROOT);
        for (String word : ENTERPRISE_WORDS) {
            if (upper.equals(word) || upper.startsWith(word + "_") || upper.endsWith("_" + word)
                    || upper.contains("_" + word + "_")) {
                return Optional.of(QueryRejectReason.ENTERPRISE_DIMENSION);
            }
        }
        if (DRIVE_ATTRIBUTES.contains(upper)) {
            return Optional.of(QueryRejectReason.DRIVE_ATTRIBUTE_DIMENSION);
        }
        if (UPLOAD_GRANULARITY.contains(upper)) {
            return Optional.of(QueryRejectReason.UPLOAD_GRANULARITY_DIMENSION);
        }
        return Optional.empty();
    }
}
