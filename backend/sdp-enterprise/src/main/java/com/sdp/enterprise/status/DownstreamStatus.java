package com.sdp.enterprise.status;

import java.time.LocalDateTime;

/**
 * 一家下游企业现在的板块状态。
 *
 * @param enterpriseId     企业标识
 * @param status           板块状态
 * @param statusVersion    状态版本号，从 1 起，每变一次加 1
 * @param statusChangedAt  最近一次状态变化的时间
 * @param pausedBy         是谁暂停的；只在已暂停、以及从已暂停进入的退出冷静期里有值
 * @param exitRequestedAt  申请退出的时间；只在退出冷静期和已退出时有值
 * @param coolingOffEndsAt 冷静期结束的时间；只在退出冷静期和已退出时有值
 */
public record DownstreamStatus(long enterpriseId, SectorStatus status, long statusVersion,
        LocalDateTime statusChangedAt, StatusActorType pausedBy, LocalDateTime exitRequestedAt,
        LocalDateTime coolingOffEndsAt) {
}
