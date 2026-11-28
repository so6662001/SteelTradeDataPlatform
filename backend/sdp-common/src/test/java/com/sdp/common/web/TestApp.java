package com.sdp.common.web;

import com.sdp.common.api.ApiResponse;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 只给测试用的应用和接口，用来触发各种出错的情况。 */
@SpringBootApplication
public class TestApp {

    public record Order(@NotBlank String name, @NotNull BigDecimal qty, @Size(max = 5) String remark,
                        LocalDate bizDate) {
    }

    @RestController
    static class TestController {

        @GetMapping("/t/ok")
        ApiResponse<Map<String, String>> ok() {
            return ApiResponse.ok(Map.of("hello", "world"));
        }

        @GetMapping("/t/context")
        ApiResponse<Map<String, Object>> context() {
            return ApiResponse.ok(Map.of(
                    "requestId", String.valueOf(RequestContext.requestId()),
                    "loggedIn", RequestContext.currentUser().isPresent()));
        }

        @GetMapping("/t/login-then-leak")
        ApiResponse<Void> loginThenLeak() {
            RequestContext.setCurrentUser(new CurrentUser(1L, 2L, com.sdp.common.context.PortalSide.UPSTREAM, null));
            return ApiResponse.ok();
        }

        @GetMapping("/t/need-login")
        ApiResponse<Long> needLogin() {
            return ApiResponse.ok(RequestContext.requireEnterpriseId());
        }

        @GetMapping("/t/biz-error")
        ApiResponse<Void> bizError() {
            throw new BizException(CommonErrorCode.STATE_CONFLICT);
        }

        @GetMapping("/t/biz-error-custom")
        ApiResponse<Void> bizErrorCustom() {
            throw new BizException(CommonErrorCode.RESOURCE_NOT_FOUND, "数据池不存在");
        }

        @GetMapping("/t/internal-biz-error")
        ApiResponse<Void> internalBizError() {
            throw new BizException(CommonErrorCode.SERVICE_UNAVAILABLE, "连不上 starrocks:9030 secret-host");
        }

        @GetMapping("/t/boom")
        ApiResponse<Void> boom() {
            throw new IllegalStateException("SELECT * FROM sdp_detail.sales_line WHERE enterprise_id = 42 -- 某某钢贸 1280 吨");
        }

        @PostMapping("/t/order")
        ApiResponse<Order> order(@Valid @RequestBody Order order) {
            return ApiResponse.ok(order);
        }

        @GetMapping("/t/param")
        ApiResponse<Integer> param(@RequestParam @Min(1) int page, @RequestParam LocalDate day) {
            return ApiResponse.ok(page);
        }
    }
}
