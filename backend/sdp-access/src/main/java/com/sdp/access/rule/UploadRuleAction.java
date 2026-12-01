package com.sdp.access.rule;

/**
 * 规则版本上能做的动作，和 SM-09 的七条转换一一对应。
 */
public enum UploadRuleAction {

    /** 新建或基于历史版本编辑：出来一份草稿。 */
    EDIT,
    /** 试算后保存，生效时间在将来。 */
    SAVE_SCHEDULED,
    /** 试算后保存，立即生效。 */
    SAVE_NOW,
    /** 到生效时间（系统）。 */
    ACTIVATE,
    /** 取消待生效。 */
    CANCEL,
    /** 新版本生效，现行的版本被取代（系统）。 */
    RETIRE,
    /** 回滚：以这个版本的内容新建草稿。 */
    ROLLBACK
}
