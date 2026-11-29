package com.sdp.enterprise.status;

/**
 * 订阅下游企业板块状态变更。把实现注册成 Spring 的 bean 就会收到。
 *
 * <p>实现要注意：
 * <ul>
 *   <li>是在改状态的事务提交以后调用的，要写库自己开事务；</li>
 *   <li>至少一次：同一个事件可能再来，按 {@link SectorStatusChangedEvent#eventId()} 去重，
 *       或者丢掉版本号不大于已经处理过的；</li>
 *   <li>抛了异常，这个事件算没发成，过一会儿会连同这家企业后面的事件按顺序重发给全部订阅方；
 *       所以处理不了的事件不要一直抛异常，会把这家企业后面的事件都堵住。</li>
 * </ul>
 */
public interface SectorStatusListener {

    void onSectorStatusChanged(SectorStatusChangedEvent event);
}
