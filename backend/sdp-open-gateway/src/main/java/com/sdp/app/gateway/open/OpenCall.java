package com.sdp.app.gateway.open;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 一次已经通过网关检查的调用。处理方法的参数里写一个 OpenCall 就能拿到。
 *
 * <p>处理方法受理了一个批次以后调 {@link #batchNo(String)}，调用日志里就带上批次号。
 */
public final class OpenCall {

    static final String ATTRIBUTE = OpenCall.class.getName();

    private final OpenCaller caller;
    private final byte[] body;
    private final String idempotencyKey;
    private final Integer rowCount;
    private volatile String batchNo;

    public OpenCall(OpenCaller caller, byte[] body, String idempotencyKey, Integer rowCount) {
        this.caller = caller;
        this.body = body;
        this.idempotencyKey = idempotencyKey;
        this.rowCount = rowCount;
        this.batchNo = idempotencyKey;
    }

    /** 这个请求对应的调用；不是开放接口的请求返回 null。 */
    public static OpenCall of(HttpServletRequest request) {
        return (OpenCall) request.getAttribute(ATTRIBUTE);
    }

    public void bind(HttpServletRequest request) {
        request.setAttribute(ATTRIBUTE, this);
    }

    public OpenCaller caller() {
        return caller;
    }

    /** 请求体的原始字节（验签用的就是它）。没有请求体是长度为 0 的数组。不要改里面的内容。 */
    public byte[] body() {
        return body;
    }

    /** 幂等键；接口没声明要幂等键时是 null。 */
    public String idempotencyKey() {
        return idempotencyKey;
    }

    /** 网关数出来的明细行数；接口没声明要数行时是 null。 */
    public Integer rowCount() {
        return rowCount;
    }

    /** 批次号。默认是幂等键。 */
    public String batchNo() {
        return batchNo;
    }

    public void batchNo(String batchNo) {
        this.batchNo = batchNo;
    }
}
