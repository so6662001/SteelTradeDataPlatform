package com.sdp.enterprise.scope;

/** 对范围外品类的请求是从哪个入口来的（OP-26 的监控按它分）。 */
public enum ScopeRequestEntry {

    PAGE("页面查询"),
    QUERY_PLAN("保存的查询方案"),
    EXPORT("导出"),
    PULL_API("数据拉取接口"),
    SCHEDULED_TASK("定时任务"),
    OTHER("其他");

    private final String label;

    ScopeRequestEntry(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 库里存的入口对应哪一个；认不得的算“其他”。 */
    public static ScopeRequestEntry of(String name) {
        for (ScopeRequestEntry entry : values()) {
            if (entry.name().equals(name)) {
                return entry;
            }
        }
        return OTHER;
    }
}
