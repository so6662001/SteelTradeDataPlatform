package com.sdp.enterprise.listing;

import java.time.LocalDateTime;

/**
 * 上架状态、上架方式、企业画像的一条变更记录。也是本模块领域事件的内容（{@link ListingEventListener}）。
 *
 * @param enterpriseId   企业标识
 * @param changeId       变更标识，按时间递增
 * @param type           类型
 * @param transition     SM-05 的哪一条转换；没有走转换时为 null（未上架时选“不上架”）
 * @param fromStatus     变更前的上架状态
 * @param toStatus       变更后的上架状态
 * @param mode           变更后的上架方式
 * @param profileVersion 涉及的画像是第几版；不涉及画像时为 null
 * @param summary        变更的内容，给人看的
 * @param effectiveAt    对厂家什么时候生效；等审核的为 null
 * @param actorType      谁做的
 * @param actorUserId    操作人；系统做的为 null
 * @param actorName      操作人的姓名；系统做的为 null
 * @param occurredAt     发生的时间
 */
public record ListingChange(long enterpriseId, long changeId, ListingChangeType type, ListingTransition transition,
        ListingStatus fromStatus, ListingStatus toStatus, ListingMode mode, Integer profileVersion, String summary,
        LocalDateTime effectiveAt, ListingActor actorType, Long actorUserId, String actorName,
        LocalDateTime occurredAt) {

    /** 名录里的可见情况有没有因为这次变更而变（数据池要关心的那一类）。 */
    public boolean visibilityChanged() {
        return type != ListingChangeType.STATUS || fromStatus == ListingStatus.LISTED
                || toStatus == ListingStatus.LISTED;
    }
}
