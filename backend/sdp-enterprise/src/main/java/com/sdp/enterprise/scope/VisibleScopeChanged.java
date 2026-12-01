package com.sdp.enterprise.scope;

import java.time.LocalDate;
import java.util.List;

/**
 * 领域事件：一个购买主体的可见范围变了（SM-02“待生效 → 已执行”）。变更单执行的事务提交以后，在执行的线程里同步发出，
 * 订阅方出错只记日志，不影响执行的结果。
 *
 * <p>给后面的任务订阅：统计引擎让预聚合和缓存失效重建；导出让含移出大类的文件停止下载、定时任务失效；
 * 查询方案让条件失效；数据池把只因移出的大类入池的企业列入下一周期移出（PRD 04 的联动表）。这一批没有订阅方。
 *
 * <p>事件里的“之后的范围”是执行的那一刻算的。订阅方要用最新的范围，问
 * {@link com.sdp.enterprise.qualification.QualificationScopeQueries}，不要把事件里的当成现在的。
 *
 * @param buyerId       购买主体
 * @param enterpriseId  资格登记在哪家成员企业名下
 * @param changeId      变更单
 * @param type          增加还是减少
 * @param categoryCodes 这次加入或者移出的大类
 * @param effectiveDate 生效日
 * @param scopeAfter    执行以后这个购买主体的可见范围（各成员企业有效资格大类的并集）；资格不是有效的时候是空的
 */
public record VisibleScopeChanged(long buyerId, long enterpriseId, long changeId, ScopeChangeType type,
        List<String> categoryCodes, LocalDate effectiveDate, List<String> scopeAfter) {

    public VisibleScopeChanged {
        categoryCodes = List.copyOf(categoryCodes);
        scopeAfter = List.copyOf(scopeAfter);
    }

    /** 这次是不是把大类移出了范围。 */
    public boolean reduced() {
        return type == ScopeChangeType.REDUCE;
    }
}
