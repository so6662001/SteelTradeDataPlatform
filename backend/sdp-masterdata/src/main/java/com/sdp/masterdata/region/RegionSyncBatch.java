package com.sdp.masterdata.region;

import java.time.LocalDateTime;

/**
 * 一个行政区划同步批次。最新的一个就是字典现在的版本。
 *
 * @param syncId         批次标识
 * @param syncSeq        第几批，从 1 起连续
 * @param version        版本标签
 * @param origin         来历
 * @param sourceNote     数据来源的说明
 * @param addedCount     新增的代码数
 * @param renamedCount   更名的代码数
 * @param movedCount     改了上级的代码数
 * @param disabledCount  停用的代码数
 * @param reenabledCount 重新启用的代码数
 * @param operatorName   操作人的姓名
 * @param appliedAt      生效时间
 */
public record RegionSyncBatch(long syncId, int syncSeq, String version, RegionSyncOrigin origin, String sourceNote,
                              int addedCount, int renamedCount, int movedCount, int disabledCount,
                              int reenabledCount, String operatorName, LocalDateTime appliedAt) {
}
