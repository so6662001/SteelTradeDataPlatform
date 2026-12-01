package com.sdp.app.gateway.web;

import com.sdp.app.gateway.open.OpenApi;
import com.sdp.app.gateway.open.OpenCaller;
import com.sdp.app.gateway.open.OpenClock;
import com.sdp.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.OffsetDateTime;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 连通性检查：验证密钥、签名、IP 白名单是否配置正确，不写任何数据。
 *
 * <p>不算限流：对接的一方排查问题时会反复调它，不该占掉上传的额度；原型里它的错误码也没有 4001。
 */
@RestController
@Tag(name = "连通性检查")
public class PingController {

    private final OpenClock clock;

    public PingController(OpenClock clock) {
        this.clock = clock;
    }

    @Schema(name = "OpenPingResult", description = "连通性检查的结果")
    public record OpenPingResult(
            @Schema(description = "应用标识", requiredMode = Schema.RequiredMode.REQUIRED) String appKey,
            @Schema(description = "来源系统编码", requiredMode = Schema.RequiredMode.REQUIRED) String sourceSystem,
            @Schema(description = "应用的环境：PROD 正式环境，SANDBOX 沙箱环境", requiredMode = Schema.RequiredMode.REQUIRED,
                    allowableValues = {"PROD", "SANDBOX"}) String env,
            @Schema(description = "平台的当前时间（东八区）", requiredMode = Schema.RequiredMode.REQUIRED)
            OffsetDateTime serverTime) {
    }

    @GetMapping("/openapi/v1/ping")
    @OpenApi(rateLimited = false)
    @Operation(operationId = "openPing", summary = "连通性检查",
            description = "验证密钥、签名、IP 白名单是否配置正确。不写任何数据，不算限流。")
    public ApiResponse<OpenPingResult> ping(OpenCaller caller) {
        return ApiResponse.ok(new OpenPingResult(caller.appKey(), caller.sourceSystem(), caller.env().name(),
                clock.offsetNow()));
    }
}
