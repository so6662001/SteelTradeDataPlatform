package com.sdp.common.params;

/**
 * 参数改了以后什么时候起作用。这是给读参数的一方的约定：变更“已生效”以后，新值从哪里开始用。
 */
public enum ParamEffect {

    /** 生效后的下一个发布批次起按新值计算。聚合在批次开始时取一份参数快照，批次中途不换 */
    NEXT_PUBLISH_BATCH("下一个发布批次"),
    /** 生效后开始的下一个周期起按新值评定；已发布的周期不改（OP-21） */
    NEXT_CYCLE("下一个周期"),
    /** 生效后马上按新值处理 */
    IMMEDIATE("马上");

    private final String label;

    ParamEffect(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
