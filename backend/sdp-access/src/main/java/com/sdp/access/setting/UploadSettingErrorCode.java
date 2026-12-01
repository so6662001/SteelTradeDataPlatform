package com.sdp.access.setting;

import com.sdp.common.error.ErrorCode;

/**
 * 上传设置与粒度的错误码，占用 x9xx 子段里后两位 40 到 59 的号（登记在 backend/README.md 的“上传设置与粒度”一节）。
 *
 * <p>这里是页面接口（下游经销端）和模块内的服务用的。ERP 按错的粒度上传时返回的 3004（原型的开放接口文档定的）
 * 由开放接入网关和上传的任务返回，不在这里。提示会返回给调用方，不带企业名称和内部细节。
 */
public enum UploadSettingErrorCode implements ErrorCode {

    /** 来源系统就是这个环境里某个应用登记的来源系统；别家企业的按“没有”处理。 */
    UPLOAD_SETTING_SOURCE_NOT_FOUND(3940, 404, "本企业在这个环境里没有这个来源系统"),

    /** 别家企业的切换也按“没有”处理。 */
    UPLOAD_GRAIN_SWITCH_NOT_FOUND(3941, 404, "没有这次粒度切换"),

    /** SM-10 里从现在的状态出发没有这条转换（已生效、已取消的都是终点）。 */
    UPLOAD_GRAIN_TRANSITION_NOT_ALLOWED(3942, 409, "这次粒度切换当前的状态不允许这个操作"),

    /** 读到以后、更新之前，这次切换被别的操作改了。 */
    UPLOAD_GRAIN_SWITCH_CONFLICT(3943, 409, "这次粒度切换刚刚被别的操作改过，请刷新后再试"),

    /** DN-84：生效业务日期不早于次日。 */
    UPLOAD_GRAIN_EFFECTIVE_DATE_TOO_EARLY(3944, 400, "生效业务日期不能早于明天"),

    UPLOAD_GRAIN_SAME_AS_CURRENT(3945, 400, "目标粒度和现在用的粒度相同"),

    UPLOAD_GRAIN_PENDING_EXISTS(3946, 409, "这个来源系统已经有一条待生效的切换"),

    /** 频率上限（N-09，平台参数“粒度切换频率”）。 */
    UPLOAD_GRAIN_SWITCH_LIMIT_REACHED(3947, 409, "这个来源系统本月的切换次数已经到上限"),

    /** 到了生效业务日期的切换已经在起作用，只是系统还没来得及把它标成已生效。 */
    UPLOAD_GRAIN_CANCEL_TOO_LATE(3948, 409, "已经到了生效业务日期，不能撤销"),

    /** 没有写明环境、来源系统、目标粒度、生效业务日期、业务日期、品名、声明、收到数据的时间，或者一页的大小不在范围里。 */
    UPLOAD_SETTING_REQUEST_INVALID(3949, 400, "上传设置的请求内容不完整或者不对"),

    /** 规格写法声明只有焊管、镀锌管有（DN-131）；方矩管、板材和别的品名不需要声明。 */
    SPEC_WRITING_PRODUCT_NOT_SUPPORTED(3950, 400, "这个品名不需要声明规格写法，只有焊管、镀锌管可以声明"),

    /** 选的品名现在的声明都已经是要改成的那一种。 */
    SPEC_WRITING_SAME_AS_CURRENT(3951, 400, "与当前声明相同，无需保存"),

    /** 读到以后、保存之前，这个品名的声明被别的操作改了。 */
    SPEC_WRITING_CONFLICT(3952, 409, "规格写法声明刚刚被别的操作改过，请刷新后再试");

    private final int code;
    private final int httpStatus;
    private final String message;

    UploadSettingErrorCode(int code, int httpStatus, String message) {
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
