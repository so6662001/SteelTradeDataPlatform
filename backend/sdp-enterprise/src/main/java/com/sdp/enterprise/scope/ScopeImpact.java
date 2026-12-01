package com.sdp.enterprise.scope;

import java.util.Collection;

/**
 * 减少资格大类受影响的内容（UP-117、OP-26）：四个数。来源没有接入时四个都是 null（不是 0：0 是“查过了，没有”）。
 *
 * @param poolEnterprises 只因这些大类进入数据池的企业数
 * @param exportFiles     内容含这些大类的导出文件数
 * @param scheduledTasks  含这些大类的定时发送和拉取任务数
 * @param queryPlans      涉及这些大类的查询方案数
 */
public record ScopeImpact(Integer poolEnterprises, Integer exportFiles, Integer scheduledTasks, Integer queryPlans) {

    /** 没有来源。 */
    public static final ScopeImpact UNKNOWN = new ScopeImpact(null, null, null, null);

    public ScopeImpact {
        boolean any = poolEnterprises != null || exportFiles != null || scheduledTasks != null || queryPlans != null;
        boolean all = poolEnterprises != null && exportFiles != null && scheduledTasks != null && queryPlans != null;
        if (any && !all) {
            throw new IllegalArgumentException("四个数要么都有，要么都没有");
        }
        if (all && (poolEnterprises < 0 || exportFiles < 0 || scheduledTasks < 0 || queryPlans < 0)) {
            throw new IllegalArgumentException("受影响的数不能是负的");
        }
    }

    /** 四个数有没有来源。 */
    public boolean available() {
        return poolEnterprises != null;
    }

    /** 几个大类的合计。有一个没有来源，合计就没有来源；一个大类都没有也算没有来源。 */
    public static ScopeImpact sum(Collection<ScopeImpact> parts) {
        if (parts.isEmpty() || parts.stream().anyMatch(part -> !part.available())) {
            return UNKNOWN;
        }
        int pool = 0;
        int files = 0;
        int tasks = 0;
        int plans = 0;
        for (ScopeImpact part : parts) {
            pool += part.poolEnterprises();
            files += part.exportFiles();
            tasks += part.scheduledTasks();
            plans += part.queryPlans();
        }
        return new ScopeImpact(pool, files, tasks, plans);
    }
}
