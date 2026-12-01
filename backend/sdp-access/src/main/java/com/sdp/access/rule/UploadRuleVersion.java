package com.sdp.access.rule;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 一家企业一种数据类型的规则的一个版本（表 upload_rule_version 的一行；草稿也是一行）。
 *
 * @param versionNo           版本号，保存时才有；从来没有保存过的草稿为 null
 * @param contentDigest       条件内容的指纹
 * @param trialDigest         最近一次试算时内容的指纹；没有试算过为 null
 * @param rollbackOfVersionNo 内容取自哪个历史版本（回滚生成的草稿）；不是回滚来的为 null
 * @param changeSummary       变更摘要；保存时才有
 * @param effectiveAt         生效时间；保存时才有
 * @param editedBy            修改人：草稿是最近改它的人，保存以后是保存的人
 * @param editedByRole        修改人当时的角色编码
 * @param editedAt            修改时间
 */
public record UploadRuleVersion(long versionId, long enterpriseId, UploadRuleDataType dataType, Integer versionNo,
                                UploadRuleStatus status, List<UploadRuleCondition> conditions, String contentDigest,
                                String trialDigest, LocalDateTime trialedAt, Integer rollbackOfVersionNo,
                                String changeSummary, String changeNote, LocalDateTime effectiveAt, long editedBy,
                                String editedByName, String editedByRole, LocalDateTime editedAt,
                                LocalDateTime activatedAt, LocalDateTime retiredAt, LocalDateTime createdAt,
                                LocalDateTime updatedAt) {

    public UploadRuleVersion {
        conditions = List.copyOf(conditions);
    }

    /** 现在这份内容试算过没有（DN-24）。试算以后内容又改了的不算。 */
    public boolean trialed() {
        return trialDigest != null && trialDigest.equals(contentDigest);
    }

    /**
     * 按时间算，这个版本在这一刻是什么状态。到期标状态的任务会晚几分钟，这里不等它：
     * 待生效的到了生效时间就算生效中；生效中的在后一个版本到了生效时间以后就算已失效。
     *
     * @param supersededAt 后一个版本（已保存、生效时间在它之后最近的那个）的生效时间；没有后一个版本为 null
     */
    public UploadRuleStatus statusAt(LocalDateTime now, LocalDateTime supersededAt) {
        if (status == UploadRuleStatus.DRAFT || status == UploadRuleStatus.RETIRED) {
            return status;
        }
        if (supersededAt != null && !supersededAt.isAfter(now)) {
            return UploadRuleStatus.RETIRED;
        }
        return effectiveAt.isAfter(now) ? UploadRuleStatus.PENDING : UploadRuleStatus.ACTIVE;
    }

    /** 待生效而且还没到生效时间：只有这时候能取消。 */
    public boolean cancellable(LocalDateTime now) {
        return status == UploadRuleStatus.PENDING && effectiveAt.isAfter(now);
    }
}
