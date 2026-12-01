package com.sdp.app.gateway.it;

import com.sdp.app.gateway.open.OpenApi;
import com.sdp.app.gateway.open.OpenCall;
import com.sdp.app.gateway.open.OpenCaller;
import com.sdp.app.gateway.open.OpenErrorCode;
import com.sdp.app.gateway.open.OpenIngestPublisher;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.error.BizException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 只在测试里有的几个开放接口，用来把网关的公共部分从头到尾走一遍（这一批正式的开放接口只有连通性检查）。
 * 写法就是 backend/README.md“怎么加一个开放接口”说的写法。
 *
 * <p>标了 TestComponent：别的测试起应用时扫不到它，只有写明引入它的测试里才有。
 */
@TestComponent
@RestController
public class ItOpenController {

    private final OpenIngestPublisher publisher;
    private final AtomicInteger accepted = new AtomicInteger();

    public ItOpenController(OpenIngestPublisher publisher) {
        this.publisher = publisher;
    }

    /** 受理了几次（进到处理方法里的次数）。 */
    public int accepted() {
        return accepted.get();
    }

    /** 上传：收数据、要幂等键、数 rows 的行数；受理后写消息队列，返回 202。 */
    @PostMapping("/openapi/v1/it/upload")
    @OpenApi(acceptsData = true, idempotent = true, rowsField = "rows")
    public ResponseEntity<ApiResponse<Map<String, Object>>> upload(OpenCall call) {
        publisher.publish(call.caller(), "IT_SALES", call.batchNo(), call.body());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("batchNo", call.batchNo());
        data.put("rows", call.rowCount());
        data.put("seq", accepted.incrementAndGet());
        return ResponseEntity.accepted().body(ApiResponse.ok(data, "已受理"));
    }

    /** 查询：不收数据、算限流。 */
    @PostMapping("/openapi/v1/it/query")
    @OpenApi
    public ApiResponse<Map<String, Object>> query(OpenCaller caller, OpenCall call) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("enterpriseId", caller.enterpriseId());
        data.put("env", caller.env().name());
        data.put("bodyBytes", call.body().length);
        return ApiResponse.ok(data);
    }

    /** 处理方法自己报业务错误。 */
    @PostMapping("/openapi/v1/it/reject")
    @OpenApi(idempotent = true)
    public ApiResponse<Void> reject() {
        throw new BizException(OpenErrorCode.OUT_OF_BACKFILL_WINDOW);
    }

    @GetMapping("/openapi/v1/it/items/{id}")
    @OpenApi
    public ApiResponse<Map<String, Object>> item(@PathVariable("id") long id,
            OpenCaller caller) {
        return ApiResponse.ok(Map.of("id", id, "appKey", caller.appKey()));
    }
}
