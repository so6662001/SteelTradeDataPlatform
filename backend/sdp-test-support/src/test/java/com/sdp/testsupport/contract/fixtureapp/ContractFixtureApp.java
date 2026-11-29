package com.sdp.testsupport.contract.fixtureapp;

import com.sdp.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 只给测试用的夹具应用：照 contracts/fixtures/sdp-fixture-api.yaml 实现的一组接口，
 * 用来证明契约一致性的比对器读得懂 springdoc 真实输出的接口文档。它也是“后端怎么写才和契约对得上”的例子：
 * 返回内容里必有的字段标 {@code requiredMode = REQUIRED}，可以是 null 的字段在类型里写上 null。
 */
@SpringBootApplication
public class ContractFixtureApp {

    public enum OrderStatus { pending, paid, canceled }

    public record OrderLine(@NotBlank String productName, @NotNull @DecimalMin("0") BigDecimal quantity) {
    }

    public record Order(
            @Schema(requiredMode = RequiredMode.REQUIRED) String orderId,
            @Schema(requiredMode = RequiredMode.REQUIRED) OrderStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<OrderLine> lines,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"number", "null"}) BigDecimal amount,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime createdAt,
            @Size(max = 200) String remark) {
    }

    public record OrderPage(
            @Schema(requiredMode = RequiredMode.REQUIRED) @Min(0) int total,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<Order> items) {
    }

    public record OrderSubmit(@NotEmpty @Valid List<OrderLine> lines, @Size(max = 200) String remark) {
    }

    public record StatRow(
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"number", "null"}) BigDecimal quantity,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String contribBand) {
    }

    public record Stats(
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate dataDate,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<StatRow> rows,
            @Schema(requiredMode = RequiredMode.REQUIRED) Map<String, String> units) {
    }

    @RestController
    static class OrderController {

        @GetMapping("/api/fixture/orders")
        ApiResponse<OrderPage> list(@RequestParam(required = false) OrderStatus status,
                                    @RequestParam(required = false) @Size(max = 50) String keyword,
                                    @RequestParam LocalDate dateFrom,
                                    @RequestParam LocalDate dateTo,
                                    @RequestParam @Min(1) int page,
                                    @RequestParam(required = false) @Min(1) @Max(100) Integer pageSize) {
            return ApiResponse.ok(new OrderPage(0, List.of()));
        }

        @PostMapping("/api/fixture/orders")
        ApiResponse<Order> submit(@Valid @RequestBody OrderSubmit body) {
            return ApiResponse.ok(new Order("1", OrderStatus.pending, body.lines(), null, OffsetDateTime.now(), body.remark()));
        }

        @GetMapping("/api/fixture/orders/{orderId}")
        ApiResponse<Order> get(@PathVariable String orderId) {
            return ApiResponse.ok(new Order(orderId, OrderStatus.paid, List.of(), null, OffsetDateTime.now(), null));
        }

        @PostMapping("/api/fixture/orders/{orderId}/cancel")
        ApiResponse<Void> cancel(@PathVariable String orderId) {
            return ApiResponse.ok();
        }

        @GetMapping("/api/fixture/stats")
        ApiResponse<Stats> stats(@RequestParam String category, @RequestParam(required = false) List<String> regions) {
            return ApiResponse.ok(new Stats(LocalDate.now(), List.of(), Map.of()));
        }
    }

    /** 只在替身生效时才有的地址放 /stub/ 下，不进契约，比对时不看。 */
    @RestController
    static class StubController {

        @GetMapping("/stub/fixture/login")
        ApiResponse<String> stubLogin() {
            return ApiResponse.ok("替身登录页");
        }
    }
}
