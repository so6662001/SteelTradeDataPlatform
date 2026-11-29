package com.sdp.masterdata.region;

import java.time.LocalDateTime;

/**
 * 地区与标准仓库变更日志的一条（PG-O08“变更日志”：时间、操作人、对象、变更内容、影响评估）。
 *
 * @param logId        标识
 * @param objectType   变更的是行政区划还是标准仓库
 * @param objectId     仓库标识，或者同步批次标识
 * @param objectName   仓库名称，或者“行政区划”
 * @param action       做了什么
 * @param content      变更内容
 * @param impact       影响评估；没有时为 null
 * @param operatorName 操作人的姓名
 * @param occurredAt   发生时间
 */
public record RegionChangeLogEntry(long logId, ObjectType objectType, String objectId, String objectName,
                                   Action action, String content, String impact, String operatorName,
                                   LocalDateTime occurredAt) {

    /** 变更的是什么。 */
    public enum ObjectType {
        REGION,
        WAREHOUSE
    }

    /** 做了什么。 */
    public enum Action {
        CREATE,
        UPDATE,
        ENABLE,
        DISABLE,
        MERGE,
        SYNC
    }
}
