package com.sdp.access;

/**
 * 应用的状态（SM-06）。
 */
public enum AccessAppStatus {

    /** 启用：现行密钥有效。 */
    ENABLED("启用"),

    /** 轮换中：新旧两把密钥并行有效，并行期到了旧密钥失效。 */
    ROTATING("轮换中"),

    /** 已停用：密钥立即失效，可以重新启用。 */
    DISABLED("已停用");

    private final String label;

    AccessAppStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
