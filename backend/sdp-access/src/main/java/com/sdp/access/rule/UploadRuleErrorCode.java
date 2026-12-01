package com.sdp.access.rule;

import com.sdp.common.error.ErrorCode;

/**
 * 上传条件规则的错误码，占用 x9xx 子段里后两位 60 到 69 的号（登记在 backend/README.md 的“上传条件规则”一节）。
 *
 * <p>这里是页面接口（下游经销端）和模块内的服务用的。开放接口“生效规则拉取”只用原型定的错误码，不用这里的。
 * 提示会返回给调用方，不带企业名称和内部细节。
 */
public enum UploadRuleErrorCode implements ErrorCode {

    /** 别家企业的版本也按“没有”处理。 */
    UPLOAD_RULE_VERSION_NOT_FOUND(3960, 404, "没有这个规则版本"),

    UPLOAD_RULE_DRAFT_NOT_FOUND(3961, 404, "这种数据类型现在没有规则草稿"),

    /** SM-09 里从现在的状态出发没有这条转换。 */
    UPLOAD_RULE_TRANSITION_NOT_ALLOWED(3962, 409, "这个规则版本当前的状态不允许这个操作"),

    /** 读到以后、更新之前，这个版本或者这种数据类型的规则被别的操作改了。 */
    UPLOAD_RULE_CONFLICT(3963, 409, "规则刚刚被别的操作改过，请刷新后再试"),

    /** DN-24：保存前必须试算。没有试算过，或者试算以后草稿又改了。 */
    UPLOAD_RULE_TRIAL_REQUIRED(3964, 409, "保存前必须先试算；草稿改过以后要重新试算"),

    /** 同一种数据类型同时只有一个待生效的版本：要改先取消它。 */
    UPLOAD_RULE_PENDING_EXISTS(3965, 409, "这种数据类型已经有一个待生效的版本，请先取消它"),

    /** 到了生效时间的版本已经在执行，只是系统还没来得及把它标成生效中。 */
    UPLOAD_RULE_CANCEL_TOO_LATE(3966, 409, "已经到了生效时间，不能取消"),

    UPLOAD_RULE_EFFECTIVE_TIME_INVALID(3967, 400, "指定的生效时间要晚于现在"),

    /** 没有写明数据类型、生效方式，或者一页的大小不在范围里。 */
    UPLOAD_RULE_REQUEST_INVALID(3968, 400, "上传条件规则的请求内容不完整或者不对"),

    /** 条件本身不对：维度、条件类型、运算、取值对不上，或者超过了条数上限。具体哪里不对写在提示里。 */
    UPLOAD_RULE_CONDITION_INVALID(3969, 400, "上传条件不对");

    private final int code;
    private final int httpStatus;
    private final String message;

    UploadRuleErrorCode(int code, int httpStatus, String message) {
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
