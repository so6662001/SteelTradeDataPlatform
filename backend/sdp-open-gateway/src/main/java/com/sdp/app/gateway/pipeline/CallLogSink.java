package com.sdp.app.gateway.pipeline;

import com.sdp.access.AccessCallRecord;

/**
 * 调用记录交到哪里去。网关对业务库只读，不自己写调用日志表；实现见 {@link MqCallLogSink}。
 *
 * <p>实现不能拖慢受理：不许在这里做会阻塞的事，交不出去就丢掉并计数。
 */
public interface CallLogSink {

    void accept(AccessCallRecord record);
}
