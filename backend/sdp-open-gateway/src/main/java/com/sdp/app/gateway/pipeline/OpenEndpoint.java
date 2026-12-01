package com.sdp.app.gateway.pipeline;

import org.springframework.web.util.pattern.PathPattern;

/**
 * 一个开放接口和它声明的检查（来自处理方法上的 {@link com.sdp.app.gateway.open.OpenApi}）。
 *
 * @param method       请求方法
 * @param pattern      路径（可以带路径变量）
 * @param api          写进调用日志的接口名：请求方法加去掉 /openapi/v1 的路径，例如 GET /ping
 * @param acceptsData  是不是收数据的接口
 * @param idempotent   要不要幂等键
 * @param rateLimited  算不算限流
 * @param maxBodyBytes 请求体上限；-1 是用默认值
 * @param rowsField    装明细行的数组的字段名；空串是不数行
 */
public record OpenEndpoint(String method, PathPattern pattern, String api, boolean acceptsData, boolean idempotent,
                           boolean rateLimited, long maxBodyBytes, String rowsField) {

    public boolean countsRows() {
        return !rowsField.isEmpty();
    }
}
