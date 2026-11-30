package com.sdp.access;

import com.sdp.common.error.ErrorCode;

/**
 * 接入应用、密钥与沙箱的错误码，占用 x8xx 子段里后两位 40 到 69 的号（登记在 backend/README.md 的“接入应用、密钥与沙箱”一节）。
 *
 * <p>提示会返回给调用方，不带企业名称、密钥和内部细节。这里是页面接口（下游经销端、平台运营后台）用的；
 * 开放接口验签失败、不在白名单这类返回给 ERP 的错误码（1001、1005 等）由网关定，不在这里。
 */
public enum AccessErrorCode implements ErrorCode {

    ACCESS_APP_NOT_FOUND(3840, 404, "应用不存在"),

    /** SM-06 里从现在的状态出发没有这条转换。 */
    ACCESS_APP_TRANSITION_NOT_ALLOWED(3841, 409, "应用当前的状态不允许这个操作"),

    /** 读到应用以后、更新之前，应用被别的操作改了。 */
    ACCESS_APP_STATUS_CONFLICT(3842, 409, "应用刚刚被别的操作改过，请刷新后再试"),

    /** FL-02：创建应用排在运营审核通过之后，正式环境和沙箱环境都一样。 */
    ACCESS_ADMISSION_REQUIRED(3843, 409, "准入通过以后才能创建应用"),

    ACCESS_APP_NAME_INVALID(3844, 400, "应用名称须填写，最长二十个字"),

    ACCESS_SOURCE_SYSTEM_INVALID(3845, 400, "来源系统编码须以大写字母开头，由大写字母、数字、短横线组成，名称须填写"),

    /** 一个应用对应一个来源系统：同一个环境里一个来源系统只能有一个应用。 */
    ACCESS_SOURCE_SYSTEM_TAKEN(3846, 409, "这个来源系统在这个环境里已经有应用了"),

    ACCESS_APP_LIMIT_REACHED(3847, 409, "这个环境里的应用数量已经到上限"),

    ACCESS_VALIDITY_INVALID(3848, 400, "密钥有效期只能选一年或两年"),

    ACCESS_PARALLEL_DAYS_INVALID(3849, 400, "并行期的天数不在允许的范围内"),

    ACCESS_WHITELIST_INVALID(3850, 400, "白名单里有不合规范的地址或网段"),

    ACCESS_WHITELIST_TOO_MANY(3851, 400, "白名单的条数超过上限"),

    ACCESS_WHITELIST_EMPTY(3852, 400, "开启白名单时至少要有一条地址或网段"),

    ACCESS_REASON_REQUIRED(3853, 400, "须写明原因"),

    /** 平台停用的应用，企业自己不能重新启用。 */
    ACCESS_DISABLED_BY_OPERATOR(3854, 409, "应用是平台停用的，须由平台重新启用"),

    /** 企业自己停用的应用，平台不替它重新启用。 */
    ACCESS_DISABLED_BY_ENTERPRISE(3855, 409, "应用是企业自己停用的，须由企业重新启用"),

    /** 调用日志只保留一段时间，筛选条件也只认固定的几种。 */
    ACCESS_LOG_FILTER_INVALID(3856, 400, "调用日志的筛选条件不对"),

    /** 密钥的加密、解密做不了：密钥端口没有接上，或者库里的密文解不开。不带原因，免得带出密钥的内容。 */
    ACCESS_SECRET_VAULT_FAILED(5840, 500, "密钥保护组件暂时不可用");

    private final int code;
    private final int httpStatus;
    private final String message;

    AccessErrorCode(int code, int httpStatus, String message) {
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
