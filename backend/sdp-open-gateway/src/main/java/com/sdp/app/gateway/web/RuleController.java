package com.sdp.app.gateway.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.access.AccessTime;
import com.sdp.access.gateway.UploadRuleGatewayReader;
import com.sdp.access.gateway.UploadRuleGatewayReader.Condition;
import com.sdp.access.gateway.UploadRuleGatewayReader.EffectiveRule;
import com.sdp.access.gateway.UploadSettingGatewayReader;
import com.sdp.app.gateway.open.OpenApi;
import com.sdp.app.gateway.open.OpenCaller;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 生效规则拉取（T-M2-04，US-S02，需求文档 DN-29）：这家企业某一刻执行的上传条件规则，ERP 拿去在本地先过滤一遍。
 * 字段照原型“接口文档”页；和原型示例不一样的地方写在契约的说明里。
 *
 * <p>薄的一层：企业取自验签通过的应用，请求里只有“哪种数据”“哪一刻”两个参数；内容由 sdp-access 的只读入口给。
 * 规则按企业配置，不分来源系统；来源系统只用来回答 erpOnly——这个来源系统今天是不是按日汇总上传
 * （问的是“上传设置查询”用的同一个只读入口）。只读，不写任何数据。
 */
@RestController
@Tag(name = "生效规则拉取")
public class RuleController {

    private static final String DAILY_SUMMARY = "DAILY_SUMMARY";
    private static final int MIN_YEAR = 2000;
    private static final int MAX_YEAR = 2999;

    private final UploadRuleGatewayReader rules;
    private final UploadSettingGatewayReader settings;

    public RuleController(UploadRuleGatewayReader rules, UploadSettingGatewayReader settings) {
        this.rules = rules;
        this.settings = settings;
    }

    @Schema(name = "OpenRuleCondition", description = "一个上传条件")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OpenRuleCondition(
            @Schema(description = "维度", requiredMode = RequiredMode.REQUIRED,
                    allowableValues = {"category", "product", "material", "mill", "warehouse", "warehouseRegion",
                        "destRegion", "customerType", "bizDate", "lineWeight", "lineQuantity", "measureType",
                        "diameter", "thickness", "width", "wallThickness", "negTolerancePct", "unitWeightKg"})
            String dim,
            @Schema(description = "运算", requiredMode = RequiredMode.REQUIRED,
                    allowableValues = {"IN", "GTE", "GT", "LT", "BETWEEN"}) String op,
            @Schema(description = "取值，都是字符串", requiredMode = RequiredMode.REQUIRED) List<String> values,
            @Schema(description = "取值的名称，和 values 一一对应；没有名称的条件没有这个字段") List<String> labels,
            @Schema(description = "这个条件是不是只能在 ERP 端执行", requiredMode = RequiredMode.REQUIRED)
            boolean erpOnly) {

        static OpenRuleCondition of(Condition each) {
            return new OpenRuleCondition(each.dim(), each.op(), each.values(),
                    each.labels().isEmpty() ? null : each.labels(), each.erpOnly());
        }
    }

    @Schema(name = "OpenRuleEffective", description = "某一刻执行的上传条件规则")
    public record OpenRuleEffective(
            @Schema(description = "规则版本号，例如 v7；没有规则时为 null", requiredMode = RequiredMode.REQUIRED,
                    types = {"string", "null"}) String version,
            @Schema(description = "这个版本的生效时间；没有规则时为 null", requiredMode = RequiredMode.REQUIRED,
                    types = {"string", "null"}, format = "date-time") OffsetDateTime effectiveFrom,
            @Schema(description = "哪种数据的规则", requiredMode = RequiredMode.REQUIRED,
                    allowableValues = {UploadRuleGatewayReader.SALES, UploadRuleGatewayReader.INVENTORY})
            String dataType,
            @Schema(description = "白名单条件：只上传符合全部条件的数据", requiredMode = RequiredMode.REQUIRED)
            List<OpenRuleCondition> include,
            @Schema(description = "黑名单条件：命中任何一个就不上传", requiredMode = RequiredMode.REQUIRED)
            List<OpenRuleCondition> exclude) {

        static OpenRuleEffective of(EffectiveRule rule) {
            return new OpenRuleEffective(rule.versionNo() == null ? null : "v" + rule.versionNo(),
                    AccessTime.offset(rule.effectiveFrom()), rule.dataType(),
                    rule.include().stream().map(OpenRuleCondition::of).toList(),
                    rule.exclude().stream().map(OpenRuleCondition::of).toList());
        }
    }

    @GetMapping("/openapi/v1/rules/effective")
    @OpenApi
    @Operation(operationId = "openGetEffectiveRules", summary = "生效规则拉取",
            description = "返回这家企业某一刻执行的上传条件规则，供 ERP 在本地过滤后只发送符合条件的数据。"
                    + "平台入口会按同一份规则再过滤一次。企业取自验签通过的应用。算限流。")
    public ApiResponse<OpenRuleEffective> effective(OpenCaller caller,
            @Parameter(description = "哪种数据的规则。SALES 销售（不传时用它），INVENTORY 库存",
                    schema = @Schema(type = "string", allowableValues = {UploadRuleGatewayReader.SALES,
                        UploadRuleGatewayReader.INVENTORY}))
            @RequestParam(value = "dataType", required = false) String dataType,
            @Parameter(description = "查哪一刻执行的规则，不传是现在。带时区的时刻，或者不带时区的东八区时刻")
            @RequestParam(value = "at", required = false) String at) {
        String type = dataType == null ? UploadRuleGatewayReader.SALES : dataType;
        if (!UploadRuleGatewayReader.knownDataType(type)) {
            throw invalid("dataType");
        }
        LocalDateTime moment = momentOf(at);
        // 只有销售规则里有“只能在 ERP 端执行”的条件；库存规则不用去问粒度
        boolean dailySummary = UploadRuleGatewayReader.SALES.equals(type)
                && settings.find(caller.enterpriseId(), caller.env(), caller.sourceSystem())
                        .map(setting -> DAILY_SUMMARY.equals(setting.grain())).orElse(false);
        return ApiResponse.ok(OpenRuleEffective.of(rules.effective(caller.enterpriseId(), type, dailySummary,
                moment)));
    }

    /**
     * at 的两种写法：带时区的时刻（换成东八区的同一刻）、不带时区的（按东八区）。
     * 地址里没有转义的 + 到这里已经成了空格，按 + 认回来。
     */
    private static LocalDateTime momentOf(String at) {
        if (at == null) {
            return null;
        }
        String text = at.strip().replace(' ', '+');
        if (text.isEmpty() || text.length() > 40) {
            throw invalid("at");
        }
        OffsetDateTime withOffset = null;
        LocalDateTime moment = null;
        try {
            withOffset = OffsetDateTime.parse(text);
        } catch (DateTimeParseException notOffset) {
            try {
                moment = LocalDateTime.parse(text);
            } catch (DateTimeParseException e) {
                throw invalid("at");
            }
        }
        // 离谱的年份不拿去换时区（最大的年份换时区会溢出），也不拿去查库
        int year = withOffset != null ? withOffset.getYear() : moment.getYear();
        if (year < MIN_YEAR || year > MAX_YEAR) {
            throw invalid("at");
        }
        return withOffset != null ? withOffset.atZoneSameInstant(AccessTime.ZONE).toLocalDateTime() : moment;
    }

    private static BizException invalid(String field) {
        return new BizException(CommonErrorCode.INVALID_FIELD_FORMAT,
                CommonErrorCode.INVALID_FIELD_FORMAT.message() + "：" + field);
    }
}
