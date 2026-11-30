package com.sdp.access;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 网关受理完一次调用以后交来的记录，由 {@link AccessCallLogWriter} 写进调用日志。
 *
 * <p>只放技术信息。提示只放错误码的固定文案，不要把吨位、金额、客户名称、密钥拼进来；请求和响应的内容不记。
 *
 * @param callId        调用标识：受理时用雪花标识生成器生成的，同一次调用重写一遍还是这个标识
 * @param enterpriseId  调用方企业
 * @param env           环境
 * @param appId         哪个应用调的
 * @param sourceSystem  来源系统编码
 * @param calledAt      调用时间（东八区）
 * @param api           接口，例如 POST /sales/batch
 * @param batchNo       批次号；没有为 null
 * @param rowCount      带了多少条；没有为 null
 * @param httpStatus    HTTP 状态
 * @param resultCode    返回的错误码，成功是 0
 * @param resultMessage 返回的提示；没有为 null
 * @param hintCodes     提示码，例如 PRICE_DROPPED；没有给空清单
 * @param durationMs    耗时，毫秒
 * @param requestId     请求追踪号；没有为 null
 */
public record AccessCallRecord(long callId, long enterpriseId, AccessEnv env, long appId, String sourceSystem,
                               LocalDateTime calledAt, String api, String batchNo, Integer rowCount, int httpStatus,
                               int resultCode, String resultMessage, List<String> hintCodes, int durationMs,
                               String requestId) {

    public AccessCallRecord {
        // 清单里的空项直接丢掉：不因为一个空的提示码让一整批日志写不进去
        hintCodes = hintCodes == null ? List.of() : hintCodes.stream().filter(Objects::nonNull).toList();
    }

    /** 成功没有：错误码是 0 就是成功。 */
    public boolean success() {
        return resultCode == 0;
    }
}
