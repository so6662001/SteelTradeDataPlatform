package com.sdp.app.gateway.web;

import com.sdp.app.gateway.open.OpenApi;
import com.sdp.app.gateway.open.OpenCaller;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.error.BizException;
import com.sdp.masterdata.dict.DictCaller;
import com.sdp.masterdata.dict.DictQueryService;
import com.sdp.masterdata.dict.DictResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 字典下发（T-M1-06，需求 MD-08、12.8）：ERP 拉取品类、材质、生产厂家与品牌、地区、枚举、统计维度模板、分段、
 * 数量单位、标准取值这九种字典。只读，不写任何数据。
 *
 * <p>字典是平台级的：每家企业、正式和沙箱拿到的都一样。内容由主数据模块的字典查询服务给（带进程内和 Redis 两级缓存），
 * 这里只做三件事：把验签认出来的调用方传过去、把字典模块的错误码换成对外的、把结果放进统一的响应。
 *
 * <p>算限流：原型里这个接口的错误码有 4001。
 */
@RestController
@Tag(name = "字典下发")
public class DictController {

    /** 地址里 type 可以取的九个值。和主数据模块的字典类型一一对应，有测试盯着。 */
    static final String CATEGORY = "category";
    static final String MATERIAL = "material";
    static final String MILL = "mill";
    static final String REGION = "region";
    static final String ENUM = "enum";
    static final String DIMENSION_TEMPLATES = "dimension-templates";
    static final String BANDS = "bands";
    static final String UNITS = "units";
    static final String DIMENSION_VALUES = "dimension-values";

    private final DictQueryService dicts;

    public DictController(DictQueryService dicts) {
        this.dicts = dicts;
    }

    @Schema(name = "OpenDictResult", description = "一种字典现行的版本和条目")
    public record OpenDictResult(
            @Schema(description = "字典类型", requiredMode = Schema.RequiredMode.REQUIRED,
                    allowableValues = {CATEGORY, MATERIAL, MILL, REGION, ENUM, DIMENSION_TEMPLATES, BANDS, UNITS,
                        DIMENSION_VALUES}) String type,
            @Schema(description = "现行的版本号", requiredMode = Schema.RequiredMode.REQUIRED) String version,
            @Schema(description = "和请求带来的 sinceVersion 比变了没有；没有带 sinceVersion 时是 true",
                    requiredMode = Schema.RequiredMode.REQUIRED) boolean changed,
            @ArraySchema(arraySchema = @Schema(description = "条目；没有变化时是空的。每种字典的条目结构不一样，见契约里的说明",
                    requiredMode = Schema.RequiredMode.REQUIRED), schema = @Schema(types = {"object"}))
            List<Object> items) {
    }

    @GetMapping("/openapi/v1/dicts/{type}")
    @OpenApi
    @Operation(operationId = "openQueryDict", summary = "字典下发",
            description = "拉取一种字典现行的版本和条目。带上本地已有的版本号（sinceVersion），和平台一样时不返回条目。算限流。")
    public ApiResponse<OpenDictResult> query(OpenCaller caller,
            @Parameter(description = "字典类型", schema = @Schema(type = "string", allowableValues = {CATEGORY, MATERIAL,
                MILL, REGION, ENUM, DIMENSION_TEMPLATES, BANDS, UNITS, DIMENSION_VALUES}))
            @PathVariable("type") String type,
            @Parameter(description = "本地已有的版本号。和平台现行的一样时 changed 是 false、不返回条目")
            @RequestParam(value = "sinceVersion", required = false) String sinceVersion) {
        DictResult result;
        try {
            result = dicts.query(new DictCaller(caller.enterpriseId(),
                    caller.sandbox() ? DictCaller.Env.SANDBOX : DictCaller.Env.PROD, sourceSystem(caller)), type,
                    sinceVersion);
        } catch (BizException e) {
            throw DictErrorTranslator.toOpen(e, "sinceVersion");
        }
        return ApiResponse.ok(new OpenDictResult(result.type(), result.version(), result.changed(),
                List.copyOf(result.items())));
    }

    private static String sourceSystem(OpenCaller caller) {
        String source = caller.sourceSystem();
        return source == null || source.isBlank() ? null : source;
    }
}
