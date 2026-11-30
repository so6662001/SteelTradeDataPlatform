package com.sdp.enterprise.listing;

import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorStatusChangedEvent;
import com.sdp.enterprise.status.SectorStatusListener;

/**
 * 企业退出板块（板块状态变成“已退出”）时把它从名录下架（PRD 04 状态联动表：退出冷静期 → 已退出时，上架 → 已下架）。
 *
 * <p>板块状态事件至少送达一次：下架只在企业还是“已上架”时做，重复收到没有影响。
 * 退出冷静期里企业还在名录里，冷静期满真正退出时才下架。
 */
public class ListingExitListener implements SectorStatusListener {

    private final ListingReviewService reviews;

    public ListingExitListener(ListingReviewService reviews) {
        this.reviews = reviews;
    }

    @Override
    public void onSectorStatusChanged(SectorStatusChangedEvent event) {
        if (event.toStatus() == SectorStatus.EXITED) {
            reviews.delistOnExit(event.enterpriseId());
        }
    }
}
