package com.sdp.access;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 一条调用日志（PG-D02“接口调用日志”）。只有调用的技术信息，没有吨位、金额这类业务数值，也没有请求和响应的内容。
 *
 * @param enterpriseId  调用方企业
 * @param env           环境
 * @param callDate      调用日期（东八区）
 * @param callId        调用标识
 * @param appId         哪个应用调的
 * @param sourceSystem  来源系统编码
 * @param calledAt      调用时间
 * @param api           接口，例如 POST /sales/batch
 * @param batchNo       批次号；没有为 null
 * @param rowCount      带了多少条；没有为 null
 * @param httpStatus    HTTP 状态
 * @param resultCode    返回的错误码，成功是 0
 * @param resultMessage 返回的提示
 * @param success       成功没有
 * @param hintCodes     提示码，例如 PRICE_DROPPED
 * @param durationMs    耗时，毫秒
 * @param requestId     请求追踪号
 */
public record AccessCallLog(long enterpriseId, AccessEnv env, LocalDate callDate, long callId, long appId,
                            String sourceSystem, LocalDateTime calledAt, String api, String batchNo,
                            Integer rowCount, int httpStatus, int resultCode, String resultMessage, boolean success,
                            List<String> hintCodes, int durationMs, String requestId) {

    public AccessCallLog {
        hintCodes = List.copyOf(hintCodes);
    }
}
