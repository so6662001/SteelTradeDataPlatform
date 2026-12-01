package com.sdp.access.rule;

/**
 * 一个条件是白名单还是黑名单（DN-22）。白名单条件之间是“且”，黑名单命中任意一条就不上传，排除优先。
 */
public enum UploadRuleMode {

    INCLUDE("只上传"),
    EXCLUDE("排除");

    private final String label;

    UploadRuleMode(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
