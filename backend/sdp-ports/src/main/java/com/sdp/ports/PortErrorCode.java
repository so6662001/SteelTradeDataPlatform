package com.sdp.ports;

import com.sdp.common.error.ErrorCode;

/**
 * 货袋子适配端口的错误码。
 *
 * <p>编号放在 x2xx 子段：1xxx 鉴权与签名、3xxx 业务状态、4xxx 限流与配额、5xxx 平台内部（PRD 08 第 10.3 节）。
 * 避开了原型“接口文档”页已经占用的编号和 {@code CommonErrorCode} 的编号，有测试检查。
 * 3xxx 里每个端口占一个十位段：320x 通用、321x 支付、322x 对公核销、323x 发票、324x 签约、325x 通知、
 * 326x 存储、327x 邀请注册、328x 企业认证。
 *
 * <p>对外的提示不带内部细节，不带金额、企业名称、手机号。
 */
public enum PortErrorCode implements ErrorCode {

    /** 回调通知的来源验证不过（签名不对、内容被改、格式不对）。 */
    CALLBACK_VERIFICATION_FAILED(1201, 401, "回调通知验证失败"),

    /** 货袋子没有这项能力。业务代码应当先看端口的 availability()，走兜底流程，而不是等这个错误。 */
    CAPABILITY_NOT_PROVIDED(3201, 409, "平台没有提供这项能力"),
    IDEMPOTENCY_KEY_CONFLICT(3202, 409, "同一个幂等键对应的请求内容不一致"),

    PAYMENT_NOT_FOUND(3211, 404, "支付单不存在"),
    ORDER_ALREADY_PAID(3212, 409, "订单已支付，不能再次支付"),
    PAYMENT_IN_PROGRESS(3213, 409, "订单已有进行中的支付"),
    PAYMENT_STATE_NOT_ALLOWED(3214, 409, "支付单当前状态不允许这个操作"),
    REFUND_NOT_ALLOWED(3215, 409, "只有已支付的支付单可以退款"),
    REFUND_EXCEEDS_PAID(3216, 422, "退款金额超过可退金额"),
    REFUND_NOT_FOUND(3217, 404, "退款单不存在"),
    REFUND_STATE_NOT_ALLOWED(3218, 409, "退款单当前状态不允许这个操作"),

    TRANSFER_CLAIM_NOT_FOUND(3221, 404, "对公转账记录不存在"),
    TRANSFER_ALREADY_VERIFIED(3222, 409, "已核销，不能重复核销或再做其他操作"),
    TRANSFER_RECEIPT_NOT_FOUND(3223, 409, "未匹配到到账流水，不能核销"),
    TRANSFER_AMOUNT_MISMATCH(3224, 409, "到账金额与应收金额不一致，不能核销"),
    TRANSFER_PAYER_MISMATCH(3225, 409, "付款户名不一致，不能核销"),
    TRANSFER_STATE_NOT_ALLOWED(3226, 409, "对公转账记录当前状态不允许这个操作"),
    TRANSFER_CLAIM_EXISTS(3227, 409, "订单已有处理中的对公转账"),

    INVOICE_NOT_FOUND(3231, 404, "发票不存在"),
    INVOICE_ALREADY_ISSUED(3232, 409, "这笔开票申请已经开具或正在开具"),
    INVOICE_STATE_NOT_ALLOWED(3233, 409, "发票当前状态不允许这个操作"),
    INVOICE_NOT_ISSUED(3234, 409, "发票不是已开具状态，不能下载"),

    SIGNING_NOT_FOUND(3241, 404, "签署任务不存在"),
    SIGNING_ALREADY_SIGNED(3242, 409, "已签署，不能撤销"),
    SIGNING_STATE_NOT_ALLOWED(3243, 409, "签署任务当前状态不允许这个操作"),
    SIGNING_NOT_SIGNED(3244, 409, "还没有签署完成，不能下载"),

    NOTIFICATION_CHANNEL_NOT_SUPPORTED(3251, 422, "这个通知通道没有开通"),
    EXTERNAL_RECIPIENT_NOT_SUPPORTED(3252, 422, "不支持向未注册的联系人发送"),
    NOTIFICATION_TEMPLATE_NOT_FOUND(3253, 422, "通知模板不存在或没有报备"),
    DELIVERY_NOT_FOUND(3254, 404, "发送记录不存在"),
    DELIVERY_STATE_NOT_ALLOWED(3255, 409, "发送记录当前状态不允许这个操作"),

    OBJECT_NOT_FOUND(3261, 404, "文件不存在"),
    OBJECT_ALREADY_EXISTS(3262, 409, "同名文件已存在，内容不同"),
    OBJECT_EXPIRED(3263, 410, "文件已过期"),
    DOWNLOAD_LINK_INVALID(3264, 403, "下载地址无效或已过期"),

    INVITE_NOT_FOUND(3271, 404, "邀请凭据不存在"),
    INVITE_EXPIRED(3272, 409, "邀请已过期"),
    INVITE_REVOKED(3273, 409, "邀请已作废"),
    INVITE_ALREADY_USED(3274, 409, "邀请链接已使用"),

    ENTERPRISE_NOT_CERTIFIED(3281, 403, "企业还没有通过企业认证"),

    NOTIFICATION_RATE_LIMITED(4201, 429, "发送过于频繁"),

    /** 调货袋子失败，可以带着同一个幂等键重试。 */
    UPSTREAM_UNAVAILABLE(5201, 503, "外部服务暂不可用"),
    /** 调货袋子超时，结果未知。带着同一个幂等键重试，或者用查询方法确认。 */
    UPSTREAM_TIMEOUT(5202, 504, "外部服务响应超时");

    private final int code;
    private final int httpStatus;
    private final String message;

    PortErrorCode(int code, int httpStatus, String message) {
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
