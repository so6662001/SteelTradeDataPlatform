package com.sdp.enterprise.listing;

import java.time.LocalDateTime;

/**
 * 一家下游企业的上架情况（SM-05）。
 *
 * @param enterpriseId          企业标识
 * @param status                上架状态
 * @param version               版本号，从 1 起，每改一次加 1；还没有上架记录时是 0
 * @param statusChangedAt       进入现在这个状态的时间；还没有上架记录时为 null
 * @param mode                  现在的上架方式；只有已上架时不是 {@link ListingMode#NONE}
 * @param requestedMode         待审核时申请的上架方式；别的状态为 null
 * @param profileVersion        现行的画像是第几版；没有时是 0
 * @param pendingProfileVersion 随上架申请等待审核的画像是第几版；别的状态为 null
 * @param latestProfileVersion  画像已经用到第几版
 * @param appliedBy             最近一次申请上架的人
 * @param appliedAt             最近一次申请上架的时间
 * @param reviewConclusion      最近一次审核的结论
 * @param reviewNote            最近一次审核写的意见
 * @param reviewedBy            最近一次审核的人
 * @param reviewedAt            最近一次审核的时间
 * @param listedAt              最近一次上架（审核通过）的时间
 * @param delistReason          最近一次下架的原因
 * @param delistNote            运营下架时写的原因
 * @param delistedAt            最近一次下架的时间
 */
public record Listing(long enterpriseId, ListingStatus status, long version, LocalDateTime statusChangedAt,
        ListingMode mode, ListingMode requestedMode, int profileVersion, Integer pendingProfileVersion,
        int latestProfileVersion, Long appliedBy, LocalDateTime appliedAt, ReviewConclusion reviewConclusion,
        String reviewNote, Long reviewedBy, LocalDateTime reviewedAt, LocalDateTime listedAt,
        DelistReason delistReason, String delistNote, LocalDateTime delistedAt) {

    /** 还没有上架记录的企业：未上架。 */
    public static Listing notListed(long enterpriseId) {
        return new Listing(enterpriseId, ListingStatus.NOT_LISTED, 0, null, ListingMode.NONE, null, 0, null, 0, null,
                null, null, null, null, null, null, null, null, null);
    }

    /** 库里有没有这一行。 */
    public boolean stored() {
        return version > 0;
    }

    /** 现在在名录里（已上架）。 */
    public boolean listed() {
        return status == ListingStatus.LISTED;
    }

    /** 换了状态、方式和画像版本以后的样子，版本号加 1；别的不变。now 只在状态真的变了时才记成“进入这个状态的时间”。 */
    Listing moved(ListingStatus nextStatus, ListingMode nextMode, ListingMode nextRequestedMode,
            int nextProfileVersion, Integer nextPendingProfileVersion, int nextLatestProfileVersion,
            LocalDateTime now) {
        return new Listing(enterpriseId, nextStatus, version + 1,
                nextStatus == status && statusChangedAt != null ? statusChangedAt : now, nextMode, nextRequestedMode,
                nextProfileVersion, nextPendingProfileVersion, nextLatestProfileVersion, appliedBy, appliedAt,
                reviewConclusion, reviewNote, reviewedBy, reviewedAt, listedAt, delistReason, delistNote,
                delistedAt);
    }

    Listing applied(long userId, LocalDateTime at) {
        return new Listing(enterpriseId, status, version, statusChangedAt, mode, requestedMode, profileVersion,
                pendingProfileVersion, latestProfileVersion, userId, at, reviewConclusion, reviewNote, reviewedBy,
                reviewedAt, listedAt, delistReason, delistNote, delistedAt);
    }

    Listing reviewed(ReviewConclusion conclusion, String note, long userId, LocalDateTime at) {
        return new Listing(enterpriseId, status, version, statusChangedAt, mode, requestedMode, profileVersion,
                pendingProfileVersion, latestProfileVersion, appliedBy, appliedAt, conclusion, note, userId, at,
                conclusion == ReviewConclusion.APPROVE ? at : listedAt, delistReason, delistNote, delistedAt);
    }

    Listing delisted(DelistReason reason, String note, LocalDateTime at) {
        return new Listing(enterpriseId, status, version, statusChangedAt, mode, requestedMode, profileVersion,
                pendingProfileVersion, latestProfileVersion, appliedBy, appliedAt, reviewConclusion, reviewNote,
                reviewedBy, reviewedAt, listedAt, reason, note, at);
    }
}
