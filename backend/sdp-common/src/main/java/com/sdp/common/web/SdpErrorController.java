package com.sdp.common.web;

import com.sdp.common.api.ApiResponse;
import com.sdp.common.error.ErrorCode;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 没有经过控制器就出错的请求（例如在过滤器里被拒绝）也返回统一结构，不用框架默认的错误页。
 */
@RestController
public class SdpErrorController implements ErrorController {

    @RequestMapping("${server.error.path:${error.path:/error}}")
    public ResponseEntity<ApiResponse<Void>> error(HttpServletRequest request) {
        Object attribute = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        int status = attribute instanceof Integer value ? value : 500;
        ErrorCode errorCode = HttpStatusMapping.errorCodeOf(status);
        return ResponseEntity.status(status).body(ApiResponse.error(errorCode));
    }
}
