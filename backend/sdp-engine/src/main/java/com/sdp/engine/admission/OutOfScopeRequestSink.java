package com.sdp.engine.admission;

/**
 * 把“账号请求了可见范围之外的大类”记下来（端口；PV-116、PV-118“并记入审计”、OP-26）。
 * 准入组件在拒绝的同时调一次；这里只管记，不管拒绝。
 *
 * <p>只在请求的大类（或者所选品名所在的大类）真实存在、但不在这个主体的可见范围里时调用。
 * 请求了不存在的编码不调：那不是越权试探能确认的东西，也没有大类可记。
 *
 * <p>实现由应用接上（企业模块的范围外请求记数）。默认的实现只写一行日志。实现不得抛异常影响拒绝本身：
 * 准入组件会接住它的异常，照常按“无此品类”拒绝。
 */
public interface OutOfScopeRequestSink {

    /**
     * @param subject      发起请求的主体
     * @param exit         出口
     * @param categoryCode 被请求的、范围之外的大类
     */
    void record(QuerySubject subject, QueryExit exit, String categoryCode);
}
