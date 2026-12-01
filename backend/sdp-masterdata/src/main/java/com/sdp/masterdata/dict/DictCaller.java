package com.sdp.masterdata.dict;

import com.sdp.common.error.BizException;

/**
 * 谁在查字典。由接进来的一方（开放接入网关）从应用密钥认出来以后明确传进来，这里不读登录态，也不认网关的类。
 *
 * <p>字典是平台级的：每家企业、两个环境拿到的都一样，所以这些信息不参与内容和缓存，只是把“谁在查”说清楚，
 * 以后要按企业给不一样的内容（比如只对一家企业起作用的别名）时不用改入口。
 *
 * @param enterpriseId 企业标识
 * @param env          应用所在的环境
 * @param sourceSystem 来源系统；查字典的请求不带来源系统时为 null
 */
public record DictCaller(long enterpriseId, Env env, String sourceSystem) {

    /** 来源系统的编码最长多少个字符。 */
    public static final int MAX_SOURCE_SYSTEM = 64;

    /** 和接入应用的环境（sdp-access 的 AccessEnv）同名；主数据模块不依赖接入模块，所以这里另有一份。 */
    public enum Env {
        PROD,
        SANDBOX
    }

    public DictCaller {
        if (enterpriseId <= 0 || env == null
                || (sourceSystem != null && (sourceSystem.isBlank() || sourceSystem.length() > MAX_SOURCE_SYSTEM))) {
            throw new BizException(DictErrorCode.DICT_CALLER_INVALID);
        }
    }
}
