package com.sdp.masterdata.dict;

import com.sdp.common.error.ErrorCode;

/**
 * 字典接口与缓存的错误码，占用 x9xx 子段里后两位 01 至 09（登记在 backend/README.md 的“字典接口与缓存”一节）。
 *
 * <p>这些是模块里的服务用的编号。开放接口对外的编号是原型“接口文档”页定的，由网关在接进来的时候换：
 * 2901、2902 换成 2003（字段类型或格式错误），3901 换成 3007（分段字典版本失效），HTTP 状态不变。
 */
public enum DictErrorCode implements ErrorCode {

    /** 字典类型不是平台有的那几种。 */
    DICT_TYPE_INVALID(2901, 400, "字典类型不对"),

    /** sinceVersion、bandDictVersion 的写法不对：空的、太长，或者带了版本号里不会有的字符。 */
    DICT_VERSION_INVALID(2902, 400, "字典版本号的写法不对"),

    /** 调用方没有说清楚：企业标识、环境、来源系统。这是接进来的一方（网关）没有传对，不是 ERP 的错。 */
    DICT_CALLER_INVALID(2903, 400, "调用方的信息不全"),

    /** 归段后上传所用的分段字典版本不是现行的版本。提示照原型，网关对外用 3007。 */
    BAND_VERSION_EXPIRED(3901, 409, "分段字典版本失效");

    private final int code;
    private final int httpStatus;
    private final String message;

    DictErrorCode(int code, int httpStatus, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
    }

    @Override
    public int code() {
        return code;
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }

    @Override
    public String message() {
        return message;
    }
}
