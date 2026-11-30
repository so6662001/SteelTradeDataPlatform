package com.sdp.masterdata.material;

import java.time.LocalDateTime;

/**
 * 材质牌号、生产厂家与品牌变更日志的一条（PG-O07“主数据变更日志”：时间、操作人、对象、变更内容、影响评估）。只记已经生效的变更。
 *
 * @param logId        标识
 * @param objectType   变更的是牌号、生产厂家还是品牌
 * @param objectId     牌号标识、生产厂家标识或品牌标识
 * @param objectName   对象名称
 * @param action       做了什么
 * @param content      变更内容
 * @param impact       影响评估；没有时为 null
 * @param changeRef    变更单号；没有时为 null
 * @param operatorName 提交这次变更的人的姓名
 * @param occurredAt   生效时间
 */
public record MaterialChangeLogEntry(long logId, ObjectType objectType, String objectId, String objectName,
                                     Action action, String content, String impact, String changeRef,
                                     String operatorName, LocalDateTime occurredAt) {

    /** 变更的是什么。 */
    public enum ObjectType {
        /** 材质牌号。 */
        GRADE,
        /** 生产厂家。 */
        MILL,
        /** 品牌。 */
        BRAND
    }

    /** 做了什么。 */
    public enum Action {
        CREATE,
        UPDATE,
        ENABLE,
        DISABLE,
        /** 保存别名（品牌的还包括适用的大类）。 */
        ALIAS,
        /** 品牌关联到企业。 */
        LINK,
        /** 品牌解除关联。 */
        UNLINK
    }
}
