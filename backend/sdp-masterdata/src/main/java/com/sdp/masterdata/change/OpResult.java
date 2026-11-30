package com.sdp.masterdata.change;

import java.util.Map;

/**
 * 一个操作做完（或试做完）以后的情况。
 *
 * @param index    变更单里的第几个操作，从 0 起
 * @param kind     种类
 * @param summary  做了什么，一句话
 * @param before   变更前的值，名字 → 值
 * @param after    变更后的值
 * @param history  历史数据怎么办
 * @param backfill 在归一回补范围内时，待回补项要用的内容；不在范围内的为 null
 */
public record OpResult(int index, ChangeOpKind kind, String summary, Map<String, String> before,
                       Map<String, String> after, HistoryTreatment history, Backfill backfill) {

    public OpResult {
        before = before == null ? Map.of() : Map.copyOf(before);
        after = after == null ? Map.of() : Map.copyOf(after);
    }

    /**
     * @param dimLogId    统计维度变更日志里的标识（试做时那一行随后被回滚，这个标识不能留着用）
     * @param changeType  变更种类，同变更日志
     * @param productId   品名标识；不属于一个品名的为 0
     * @param productName 品名；不属于一个品名的写适用范围
     * @param changeText  规格写法或清单变更
     * @param targetSpec  去向的规格
     */
    public record Backfill(long dimLogId, String changeType, long productId, String productName, String changeText,
                           String targetSpec) {
    }
}
