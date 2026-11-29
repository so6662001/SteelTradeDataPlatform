package com.sdp.params;

/**
 * 生效方式。
 */
public enum EffectiveMode {

    /** 提交时指定生效时间 */
    AT_TIME,
    /** 复核通过后即生效；不须复核的是提交后即生效。生效时间在复核通过（或提交）时定下来，就是那一刻 */
    ON_APPROVAL
}
