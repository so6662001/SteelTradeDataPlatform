package com.sdp.access;

/**
 * 能让应用换状态的动作（SM-06）。
 */
public enum AccessAppAction {

    /** 发起轮换。 */
    ROTATE("发起轮换"),

    /** 并行期结束，旧密钥失效。由到时间执行的任务做，不是人做的。 */
    FINISH_ROTATION("并行期结束"),

    /** 停用。 */
    DISABLE("停用"),

    /** 重新启用。 */
    ENABLE("重新启用");

    private final String label;

    AccessAppAction(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
