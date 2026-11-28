package com.sdp.ports.support;

import com.sdp.common.error.BizException;
import com.sdp.common.error.ErrorCode;
import com.sdp.ports.PortErrorCode;

/**
 * 替身的故障注入：让接下来的若干次端口调用直接失败，用来测“货袋子不可用”“调用超时”的分支。
 *
 * <p>失败发生在操作执行之前，替身的状态不变；所以带着同一个幂等键重试会正常执行。
 */
public final class StubFaults {

    private int remaining;
    private ErrorCode errorCode;

    /** 接下来的 times 次调用都报这个错误。 */
    public synchronized void failNext(int times, ErrorCode code) {
        if (times < 0 || code == null) {
            throw new IllegalArgumentException("times 不能为负，code 不能为空");
        }
        this.remaining = times;
        this.errorCode = code;
    }

    /** 下一次调用报“外部服务暂不可用”。 */
    public void unavailableOnce() {
        failNext(1, PortErrorCode.UPSTREAM_UNAVAILABLE);
    }

    /** 下一次调用报“外部服务响应超时”。 */
    public void timeoutOnce() {
        failNext(1, PortErrorCode.UPSTREAM_TIMEOUT);
    }

    public synchronized void clear() {
        this.remaining = 0;
        this.errorCode = null;
    }

    /** 每个端口方法开头调用一次。 */
    public synchronized void check() {
        if (remaining > 0) {
            remaining--;
            throw new BizException(errorCode);
        }
    }
}
