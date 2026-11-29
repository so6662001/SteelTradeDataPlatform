package com.sdp.app.biz.session;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 厂家资格的状态在接口里的写法（契约的 QualStatus，PRD 04 的 SM-01）。
 */
public enum QualStatus {

    @JsonProperty("none")
    NONE("none"),
    @JsonProperty("wait1")
    WAIT1("wait1"),
    @JsonProperty("more")
    MORE("more"),
    @JsonProperty("wait2")
    WAIT2("wait2"),
    @JsonProperty("rejected")
    REJECTED("rejected"),
    @JsonProperty("ok")
    OK("ok"),
    @JsonProperty("paused")
    PAUSED("paused"),
    @JsonProperty("expired")
    EXPIRED("expired"),
    @JsonProperty("revoked")
    REVOKED("revoked");

    private final String code;

    QualStatus(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** 按编码找；不认识的一律当作“未申请”，不会因此多给什么。 */
    public static QualStatus fromCode(String code) {
        for (QualStatus status : values()) {
            if (status.code.equals(code)) {
                return status;
            }
        }
        return NONE;
    }
}
