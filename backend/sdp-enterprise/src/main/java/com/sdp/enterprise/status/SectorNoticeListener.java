package com.sdp.enterprise.status;

/**
 * 接收板块状态变化要发的通知。通知组件接进来时实现它并注册成 bean；现在只有一个写日志的实现。
 */
public interface SectorNoticeListener {

    void onSectorNotice(SectorNotice notice);
}
