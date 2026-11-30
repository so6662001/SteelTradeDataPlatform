package com.sdp.masterdata.dimension;

import java.time.LocalDateTime;

/**
 * 统计维度、分段与取值表变更日志的一条。只记已经生效的变更。
 *
 * <p>规格归一规则的每次变更在这里都有变更类型、复核时间和去向的规格（V0.13，PV-134、MD-42）；
 * 归一回补批次用 {@link #logId} 引用一次变更，{@link #historyHandling} 是 BACKFILL 的就是待回补项。
 *
 * @param logId           标识
 * @param changeType      变更类型
 * @param fromPending     是不是对待归一队列里一种写法的处理
 * @param objectType      变更的是什么
 * @param objectId        对象标识
 * @param objectName      对象名称
 * @param productId       涉及的品名；不针对一个品名的为 0
 * @param dimId           涉及的维度；不针对一个维度的为 0
 * @param enterpriseId    只对哪家企业起作用；0 是全部企业
 * @param rawText         涉及的规格写法；没有时为 null
 * @param targetCode      去向的规格：这种写法生效以后归到哪个标准规格或取值；没有时为 null
 * @param historyHandling 已经入库的历史数据怎么办
 * @param content         变更内容
 * @param impact          影响评估；没有时为 null
 * @param changeRef       变更单号；没有时为 null
 * @param operatorName    提交这次变更的人的姓名
 * @param reviewedAt      复核通过的时间；没有时为 null
 * @param occurredAt      生效时间
 */
public record DimensionChangeLogEntry(long logId, ChangeType changeType, boolean fromPending, ObjectType objectType,
                                      String objectId, String objectName, long productId, long dimId,
                                      long enterpriseId, String rawText, String targetCode,
                                      HistoryHandling historyHandling, String content, String impact,
                                      String changeRef, String operatorName, LocalDateTime reviewedAt,
                                      LocalDateTime occurredAt) {

    /** 变更类型。 */
    public enum ChangeType {
        /** 标准规格清单新增规格。 */
        SPEC_ADD,
        /** 标准取值表新增取值（含候选入表）。 */
        VALUE_ADD,
        /** 登记候选取值。 */
        CANDIDATE_ADD,
        /** 忽略候选取值。 */
        CANDIDATE_DROP,
        VALUE_ENABLE,
        VALUE_DISABLE,
        /** 登记别名或等价写法：含对到已有的标准规格、确认按公称口径还是按外径处理。 */
        ALIAS_ADD,
        ALIAS_REMOVE,
        /** 公称口径与外径对照表新增公称口径或写法。 */
        DN_ENTRY_ADD,
        DN_ENTRY_REMOVE,
        /** 新建或调整规格合并组。 */
        MERGE_GROUP_SAVE,
        MERGE_GROUP_DISSOLVE,
        /** 调整外径匹配容差。 */
        TOLERANCE_ADJUST,
        /** 分段字典发布新版本。 */
        BAND_PUBLISH,
        THEORY_WEIGHT_SAVE
    }

    /** 变更的是什么。 */
    public enum ObjectType {
        STD_VALUE,
        ALIAS,
        DN_MAP,
        MERGE_GROUP,
        TOLERANCE,
        BAND_SCHEME,
        THEORY_WEIGHT
    }

    /** 已经入库的历史数据怎么办（PRD 08 第 1.7 节）。 */
    public enum HistoryHandling {
        /** 在历史回补的适用范围内：等回补生效日按批处理，达到最小回补批量的才回补（PV-134）。 */
        BACKFILL,
        /** 不在回补的范围内：默认不重算，可以另行申请重算（PV-91、PV-128）。 */
        RECALC,
        /** 容差调小：已经入库的数据不移出。 */
        KEEP,
        /** 不涉及历史数据。 */
        NONE
    }
}
