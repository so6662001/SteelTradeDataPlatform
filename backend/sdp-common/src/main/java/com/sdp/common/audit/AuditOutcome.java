package com.sdp.common.audit;

/**
 * 一行审计记的是什么结果。名字会写进审计库，不要改名。
 */
public enum AuditOutcome {

    /** 已开始：动手之前记下的一行。结果看同一次操作的后一行；没有后一行，就是结果没有记下来。 */
    STARTED,
    /** 成功。 */
    SUCCESS,
    /** 失败，或者做了一半被回滚。 */
    FAILURE,
    /** 结果不确定：事务提交时出了说不清成败的错。 */
    UNKNOWN
}
