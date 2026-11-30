package com.sdp.masterdata.dimension;

import com.sdp.masterdata.dimension.DimensionChangeLogEntry.ChangeType;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry.HistoryHandling;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry.ObjectType;

/**
 * 统计维度、分段与取值表的领域事件，在变更提交以后经 Spring 的事件机制发出（进程内，不保证送达：
 * 应用在提交以后、发出之前停了就没有了；要保证不丢的用法，听的一方要自己能按变更日志补做）。
 *
 * <p>现在只有 {@link DimensionEventLogger} 在听，只写日志。PRD 08 第 8 节没有这些变更的通知事件，所以不发通知。要接的地方：
 * <ul>
 *   <li>字典缓存失效和字典版本号（T-M1-06）：全部事件；</li>
 *   <li>归一回补批次（T-M1-05、T-M4-10）：{@code historyHandling} 是 BACKFILL 的，按 {@code logId} 到变更日志里取这一条，
 *       记成下一个回补生效日的待回补项；</li>
 *   <li>待归一队列（M2）：{@code fromPending} 为真的，这种写法之后的数据自动归一。</li>
 * </ul>
 *
 * @param logId           这次变更在变更日志里的标识，回补批次引用它
 * @param changeType      变更类型
 * @param objectType      变更的是什么
 * @param productId       涉及的品名；不针对一个品名的为 0
 * @param dimId           涉及的维度；不针对一个维度的为 0
 * @param targetCode      去向的规格；没有时为 null
 * @param historyHandling 已经入库的历史数据怎么办
 * @param fromPending     是不是对待归一队列里一种写法的处理
 * @param changeRef       变更单号
 */
public record DimensionEvent(long logId, ChangeType changeType, ObjectType objectType, long productId, long dimId,
                             String targetCode, HistoryHandling historyHandling, boolean fromPending,
                             String changeRef) {
}
