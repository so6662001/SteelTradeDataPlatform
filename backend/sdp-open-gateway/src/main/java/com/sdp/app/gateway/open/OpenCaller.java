package com.sdp.app.gateway.open;

import com.sdp.access.AccessEnv;

/**
 * 验签通过后的调用方。处理方法的参数里写一个 OpenCaller 就能拿到，企业标识只能从这里取，不能从请求里取。
 *
 * @param enterpriseId 企业标识
 * @param appId        应用的内部标识
 * @param appKey       应用标识（请求头 X-App-Key）
 * @param env          环境：正式还是沙箱。沙箱的数据不能进正式的表和主题
 * @param sourceSystem 来源系统编码
 */
public record OpenCaller(long enterpriseId, long appId, String appKey, AccessEnv env, String sourceSystem) {

    /** 是不是沙箱的调用。 */
    public boolean sandbox() {
        return env == AccessEnv.SANDBOX;
    }
}
