package com.sdp.access.price;

import com.sdp.common.error.ErrorCode;

/**
 * 价格上传与清除的错误码，占用 x9xx 子段里后两位 70 到 79 的号（登记在 backend/README.md 的“价格上传与字段丢弃”一节）。
 *
 * <p>这里是页面接口（下游经销端）和模块内的服务用的。ERP 上传时价格字段被丢弃不是错误，是批次结果里的提示
 * （PRICE_DROPPED、FIELD_DROPPED），不在这里。提示会返回给调用方，不带企业名称和内部细节。
 */
public enum PriceUploadErrorCode implements ErrorCode {

    /** SM-11 里从现在的状态出发没有这条转换（已经开启的再开启、已经关闭的再关闭、用途没有变）。 */
    PRICE_UPLOAD_TRANSITION_NOT_ALLOWED(3970, 409, "价格上传当前的状态不允许这个操作"),

    /** 读到以后、更新之前，设置被别的操作改了。 */
    PRICE_UPLOAD_CONFLICT(3971, 409, "价格上传的设置刚刚被别的操作改过，请刷新后再试"),

    /** DN-70：开启时须阅读并确认价格数据授权条款。 */
    PRICE_UPLOAD_TERMS_NOT_CONFIRMED(3972, 400, "开启价格上传须先阅读并确认《价格数据授权条款》"),

    /** DN-73 是 P1，N-06 待确认：现在只能选“参与对上游的聚合披露”。 */
    PRICE_UPLOAD_USAGE_NOT_AVAILABLE(3973, 409, "“仅用于本企业自查与行业对标”暂未开放"),

    /** 范围、口径默认值只有开启以后才能改。 */
    PRICE_UPLOAD_NOT_ENABLED(3974, 409, "价格上传没有开启，不能修改范围和口径默认值"),

    /** 范围里有不认识的大类或品牌、写法不对、同一个维度的取值太多或太长。 */
    PRICE_UPLOAD_SCOPE_INVALID(3975, 400, "价格上传范围里有不对的取值"),

    PRICE_UPLOAD_SAME_AS_CURRENT(3976, 400, "和现在的设置相同，无需保存"),

    /** 没有登录企业、没有写明要改成什么，或者一页的大小不在范围里。 */
    PRICE_UPLOAD_REQUEST_INVALID(3977, 400, "价格上传的请求内容不完整或者不对"),

    /** 清除范围选“指定业务日期之前”时没有给日期，或者日期晚于今天；选“全部”时又给了日期。 */
    PRICE_PURGE_RANGE_INVALID(3978, 400, "清除范围不对"),

    /** SM-11、DN-70：只经营非钢材的企业没有价格上传（非钢材一期不接收价格和金额）。 */
    PRICE_UPLOAD_NOT_APPLICABLE(3979, 409, "只经营非钢材的企业没有价格上传设置");

    private final int code;
    private final int httpStatus;
    private final String message;

    PriceUploadErrorCode(int code, int httpStatus, String message) {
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
