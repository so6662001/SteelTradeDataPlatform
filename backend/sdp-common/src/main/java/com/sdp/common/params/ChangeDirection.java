package com.sdp.common.params;

/**
 * 一条变更是放宽还是收紧。说的是对下游企业数据的保护：放宽就是披露得更细、更早、门槛更低。
 */
public enum ChangeDirection {

    LOOSEN("放宽"),
    TIGHTEN("收紧"),
    /** 看不出放宽还是收紧。要不要提前公告时按放宽对待 */
    ADJUST("调整");

    private final String label;

    ChangeDirection(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
