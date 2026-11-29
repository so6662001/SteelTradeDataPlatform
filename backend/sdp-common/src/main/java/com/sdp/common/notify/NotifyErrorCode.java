package com.sdp.common.notify;

import com.sdp.common.error.ErrorCode;

/**
 * 通知组件的错误码，占用 x5xx 子段的 01 至 29（登记在 backend/README.md 的“通知组件”一节）。
 *
 * <p>提示会返回给调用方，不带内部细节。
 */
public enum NotifyErrorCode implements ErrorCode {

    /** 模板配置接口里给的事件编码或通道不认识。 */
    EVENT_NOT_FOUND(3501, 404, "没有这个通知事件或通道"),

    /** 这个事件的这个通道不能这样配：站内信不能关；发给未注册联系人的事件只有短信；外部通道要先填通道一侧的模板编码。 */
    CHANNEL_NOT_CONFIGURABLE(3502, 409, "这个通知事件的这个通道不能这样配置"),

    /** 模板里用了这个事件没有登记的变量，或者花括号没有成对。 */
    TEMPLATE_UNKNOWN_VARIABLE(3503, 422, "模板里用了这个通知事件没有的变量"),

    /** 模板的文字不合规：空的、太长、带控制字符，或者写了数量、金额。 */
    TEMPLATE_CONTENT_REJECTED(3504, 422, "模板内容不符合要求：不能为空或过长，不能带数量、价格、金额"),

    /** 保存时带的版本号和库里的对不上：别人先改了。 */
    TEMPLATE_VERSION_CONFLICT(3505, 409, "模板已经被别人修改，请刷新后再改"),

    /** 发布通知时给的内容不合规（变量多了、少了、取值不对，或者带了数量、价格）。这是代码的问题，通知没有发布，业务事务应当回滚。 */
    PUBLISH_REJECTED(5501, 500, "通知内容不符合要求，没有发出");

    private final int code;
    private final int httpStatus;
    private final String message;

    NotifyErrorCode(int code, int httpStatus, String message) {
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
