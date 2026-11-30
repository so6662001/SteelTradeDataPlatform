package com.sdp.access;

/**
 * 应用变了以后要跟着做事的一方，实现这个接口并登记成 Bean。
 *
 * <p>在改应用的那个业务库事务里调用：实现里写业务库的，和改应用一起成败；抛异常会让这次改动整个回滚，
 * 所以实现里只做必须和它一起成败的事（例如下游业务服务里把入驻步骤“创建应用与密钥”标成已完成）。
 * 只在本进程里有效，没有做跨进程的事件；网关那边的缓存靠应用的版本号失效，不靠这个。
 */
@FunctionalInterface
public interface AccessAppListener {

    void onAppEvent(AccessAppEvent event);
}
