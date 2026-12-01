package com.sdp.app.gateway.open;

import com.sdp.common.error.ErrorCode;

/**
 * 开放接口专用的错误码。编号、HTTP 状态、含义照原型“接口文档”页（docs/prototype/downstream/api-docs.html），
 * 一个都不能改；有测试拿它和原型逐条对。原型里各应用都用得到的 2002、2003、2004、4001、5001、5002
 * 在 {@link com.sdp.common.error.CommonErrorCode} 里，这里不重复。
 *
 * <p>这一批网关自己用到的是 1001 到 1005、2001、3002；其余的先登记在这里，给上传、批次查询、字典、设置这些接口用。
 */
public enum OpenErrorCode implements ErrorCode {

    INVALID_APP(1001, 401, "密钥无效或应用已停用"),
    INVALID_SIGNATURE(1002, 401, "签名错误"),
    TIMESTAMP_EXPIRED(1003, 401, "时间戳过期"),
    NONCE_REPLAYED(1004, 401, "随机串重复"),
    IP_NOT_ALLOWED(1005, 403, "IP 不在白名单"),

    PAYLOAD_TOO_LARGE(2001, 413, "报文超限"),
    CHUNK_SEQUENCE_BROKEN(2005, 400, "分片序号不连续或缺少末片标记"),

    AGREEMENT_NOT_SIGNED(3001, 403, "企业未签署《数据授权协议》"),
    UPLOAD_SUSPENDED(3002, 403, "企业已暂停上传"),
    OUT_OF_BACKFILL_WINDOW(3003, 422, "超出补传窗口"),
    GRANULARITY_MISMATCH(3004, 409, "上传粒度与当前设置不符"),
    PRODUCT_OUT_OF_SCOPE(3005, 422, "商品不在受理范围内"),
    BATCH_NOT_FOUND(3006, 404, "批次不存在"),
    BAND_DICT_VERSION_EXPIRED(3007, 409, "分段字典版本失效"),
    SUMMARY_KEY_INCOMPLETE(3008, 422, "汇总键不完整");

    private final int code;
    private final int httpStatus;
    private final String message;

    OpenErrorCode(int code, int httpStatus, String message) {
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
