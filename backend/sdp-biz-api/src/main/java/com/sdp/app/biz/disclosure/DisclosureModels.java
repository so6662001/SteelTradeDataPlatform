package com.sdp.app.biz.disclosure;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.params.EffectiveMode;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamClock;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.params.disclosure.DisclosureGranularityCodec;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;

/**
 * 分品类披露粒度页面接口的请求和返回（契约里 Disclosure 开头的结构）。
 * 接口里的时间带时区偏移；里面的时间是东八区的本地时间，和库里存的一致。
 */
public final class DisclosureModels {

    private DisclosureModels() {
    }

    static OffsetDateTime toApi(LocalDateTime time) {
        return time == null ? null : time.atZone(ParamClock.ZONE).toOffsetDateTime();
    }

    static LocalDateTime fromApi(OffsetDateTime time) {
        return time == null ? null : time.atZoneSameInstant(ParamClock.ZONE).toLocalDateTime();
    }

    /**
     * 一个大类的披露粒度，五项一起给（契约的 DisclosureGranularityValue）。
     * 整周期在请求里收成字符串：配成日、周这类不在选项里的写法，要报“整周期只能是旬、月、季、年”，而不是笼统的格式错误。
     */
    public record DisclosureGranularityValue(
            @NotNull @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureRegionGrain finestRegion,
            @NotNull @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureTimeGrain finestTime,
            @NotNull @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureSpecLevel specLevel,
            @NotNull @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureRegionGrain subProductRegion,
            @NotBlank @Schema(requiredMode = RequiredMode.REQUIRED, implementation = DisclosureWholePeriod.class)
            String wholePeriod) {

        static DisclosureGranularityValue of(DisclosureGranularity value) {
            return new DisclosureGranularityValue(value.finestRegion(), value.finestTime(), value.specLevel(),
                    value.subProductRegion(), value.wholePeriod().name());
        }

        /** 变更单里的写法；对不对由参数中心登记的变更类型查。 */
        String toContent() {
            return "{\"finestRegion\":\"" + finestRegion.name() + "\",\"finestTime\":\"" + finestTime.name()
                    + "\",\"specLevel\":\"" + specLevel.name() + "\",\"subProductRegion\":\""
                    + subProductRegion.name() + "\",\"wholePeriod\":\"" + wholePeriod.replace("\\", "\\\\")
                            .replace("\"", "\\\"") + "\"}";
        }
    }

    /** 一个大类在途的变更（契约的 DisclosureGranularityInFlight）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DisclosureGranularityInFlight(
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) ParamChangeStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) ChangeDirection direction,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureGranularityValue value,
            @Schema(requiredMode = RequiredMode.REQUIRED) String valueLabel,
            OffsetDateTime effectiveAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean submittedByMe) {

        static DisclosureGranularityInFlight of(ChangeView view) {
            if (view == null) {
                return null;
            }
            ParamChange change = view.change();
            return new DisclosureGranularityInFlight(Long.toString(change.changeId()), change.changeNo(),
                    change.status(), change.direction(),
                    DisclosureGranularityValue.of(DisclosureGranularityCodec.parse(change.afterValue())),
                    change.afterLabel(), toApi(change.effectiveAt()), view.submittedByMe());
        }
    }

    /** 一个大类现行的披露粒度（契约的 DisclosureGranularityItem）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DisclosureGranularityItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryName,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean categoryEnabled,
            Integer depth,
            String depthName,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureGranularityValue value,
            @Schema(requiredMode = RequiredMode.REQUIRED) String valueLabel,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureGranularityValue effective,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean specBandDrillOpen,
            @Schema(requiredMode = RequiredMode.REQUIRED) int versionNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean initial,
            OffsetDateTime effectiveFrom,
            DisclosureGranularityInFlight inFlight,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean canSubmit) {
    }

    /** 一个可选的取值（契约的 DisclosureGranularityOption）。 */
    public record DisclosureGranularityOption(
            @Schema(requiredMode = RequiredMode.REQUIRED) String value,
            @Schema(requiredMode = RequiredMode.REQUIRED) String label) {
    }

    /** 五项各自可选的取值，从细到粗（契约的 DisclosureGranularityOptions）。 */
    public record DisclosureGranularityOptions(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DisclosureGranularityOption> finestRegion,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DisclosureGranularityOption> finestTime,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DisclosureGranularityOption> specLevel,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DisclosureGranularityOption> subProductRegion,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DisclosureGranularityOption> wholePeriod) {

        static final DisclosureGranularityOptions ALL = new DisclosureGranularityOptions(
                Arrays.stream(DisclosureRegionGrain.values())
                        .map(v -> new DisclosureGranularityOption(v.name(), v.label())).toList(),
                Arrays.stream(DisclosureTimeGrain.values())
                        .map(v -> new DisclosureGranularityOption(v.name(), v.label())).toList(),
                // 规格层级的枚举是从粗到细登记的，这里倒过来，和别的几项一样从细到粗
                List.of(option(DisclosureSpecLevel.SPEC_BAND), option(DisclosureSpecLevel.MATERIAL),
                        option(DisclosureSpecLevel.PRODUCT)),
                Arrays.stream(DisclosureRegionGrain.values())
                        .map(v -> new DisclosureGranularityOption(v.name(), v.label())).toList(),
                Arrays.stream(DisclosureWholePeriod.values())
                        .map(v -> new DisclosureGranularityOption(v.name(), v.label())).toList());

        private static DisclosureGranularityOption option(DisclosureSpecLevel level) {
            return new DisclosureGranularityOption(level.name(), level.label());
        }
    }

    /** 各大类现行的披露粒度（契约的 DisclosureGranularityList）。 */
    public record DisclosureGranularityList(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DisclosureGranularityItem> items,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureGranularityOptions options,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureRegionGrain globalFinestRegion,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureTimeGrain globalFinestTime,
            @Schema(requiredMode = RequiredMode.REQUIRED) int loosenAnnounceMinDays,
            @Schema(requiredMode = RequiredMode.REQUIRED) int revision) {
    }

    /** 一个大类披露粒度生效过的一个版本（契约的 DisclosureGranularityVersion）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DisclosureGranularityVersion(
            @Schema(requiredMode = RequiredMode.REQUIRED) int versionNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureGranularityValue value,
            @Schema(requiredMode = RequiredMode.REQUIRED) String valueLabel,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean initial,
            OffsetDateTime effectiveFrom,
            String changeId,
            String changeNo) {

        static DisclosureGranularityVersion of(CategoryDisclosureGranularity version, String changeNo) {
            return new DisclosureGranularityVersion(version.versionNo(),
                    DisclosureGranularityValue.of(version.granularity()), version.granularity().describe(),
                    version.initial(), toApi(version.effectiveFrom()),
                    version.changeId() == null ? null : Long.toString(version.changeId()), changeNo);
        }
    }

    /** 一个大类在某个时刻生效的版本（契约的 DisclosureGranularityAt）。 */
    public record DisclosureGranularityAt(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime time,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureGranularityVersion version) {
    }

    /**
     * 提交一个大类披露粒度的变更（契约的 DisclosureGranularitySubmitRequest）。大类在地址里；谁提交的从登录态来。
     * 这里只查“有没有填”；内容合不合要求、生效时间和公告天数对不对、能不能关闭提前公告、关闭的原因填没填，
     * 都在服务层查（规则和参数中心的一样：收紧默认提前 7 天、可以关闭并填原因；放宽至少 7 天、不能关闭）。
     */
    public record DisclosureGranularitySubmitRequest(
            @NotNull @Valid DisclosureGranularityValue value,
            @NotBlank String reason,
            @NotNull EffectiveMode effectiveMode,
            OffsetDateTime effectiveAt,
            Integer announceDays,
            Boolean announceOff,
            String announceOffReason) {
    }

    /** 新建的变更（契约的 DisclosureGranularityChange）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DisclosureGranularityChange(
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) ParamChangeStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) ChangeDirection direction,
            OffsetDateTime effectiveAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) int announceDays,
            boolean announceOff,
            OffsetDateTime announcePlannedAt) {

        static DisclosureGranularityChange of(ChangeView view) {
            ParamChange change = view.change();
            return new DisclosureGranularityChange(Long.toString(change.changeId()), change.changeNo(),
                    change.status(), change.direction(), toApi(change.effectiveAt()), change.announceDays(),
                    change.announceOff(), toApi(view.announceAt()));
        }
    }
}
