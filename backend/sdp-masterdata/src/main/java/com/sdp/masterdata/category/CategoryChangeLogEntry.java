package com.sdp.masterdata.category;

import java.time.LocalDateTime;

/**
 * 品类树变更日志的一条（PG-O07“主数据变更日志”：时间、操作人、对象、变更内容、影响评估）。只记已经生效的变更。
 *
 * @param logId        标识
 * @param objectType   变更的是大类还是品名
 * @param objectId     大类标识或品名标识
 * @param objectName   对象名称
 * @param action       做了什么
 * @param content      变更内容
 * @param impact       影响评估；没有时为 null
 * @param changeRef    变更单号；没有时为 null
 * @param operatorName 提交这次变更的人的姓名
 * @param occurredAt   生效时间
 */
public record CategoryChangeLogEntry(long logId, ObjectType objectType, String objectId, String objectName,
                                     Action action, String content, String impact, String changeRef,
                                     String operatorName, LocalDateTime occurredAt) {

    /** 变更的是什么。 */
    public enum ObjectType {
        CATEGORY,
        PRODUCT
    }

    /** 做了什么。 */
    public enum Action {
        CREATE,
        UPDATE,
        ENABLE,
        DISABLE,
        /** 品名移到别的大类。 */
        MOVE,
        /** 纳入受理范围。 */
        ACCEPT,
        /** 移出受理范围。 */
        UNACCEPT,
        /** 保存兼容性规则。 */
        COMPAT
    }
}
