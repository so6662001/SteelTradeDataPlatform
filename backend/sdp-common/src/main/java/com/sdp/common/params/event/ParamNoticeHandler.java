package com.sdp.common.params.event;

/**
 * 把参数与规则变更的通知发出去。参数中心只知道“有一条通知要发”，发给谁、用哪个通知事件由实现决定
 * （业务后台里的实现接通知组件）。
 *
 * <p>正常返回就算发完了，参数中心会清掉变更单上的标记；抛异常就是没发完，下一轮从头再调一次。
 * 所以实现要能重复执行：发布通知时用只和这条变更有关的幂等键，发生日期用 {@link ParamNotice#raisedOn()}。
 * 业务后台有多个实例时，同一条通知也可能被两个实例各调一次。
 */
public interface ParamNoticeHandler {

    void handle(ParamNotice notice);
}
