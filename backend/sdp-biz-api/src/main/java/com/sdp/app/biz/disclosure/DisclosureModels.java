package com.sdp.app.biz.disclosure;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.app.biz.params.ParamChangeImpactDto;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularity;
import com.sdp.common.params.disclosure.DisclosureGranularitySnapshot;
import com.sdp.common.params.disclosure.DisclosureRegionGrain;
import com.sdp.common.params.disclosure.DisclosureSpecLevel;
import com.sdp.common.params.disclosure.DisclosureSubProductRegion;
import com.sdp.common.params.disclosure.DisclosureTimeGrain;
import com.sdp.common.params.disclosure.DisclosureWholePeriod;
import com.sdp.params.EffectiveMode;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamClock;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.params.disclosure.DisclosureCategory;
import com.sdp.params.disclosure.DisclosureGranularityCodec;
import com.sdp.params.disclosure.DisclosureWholePeriods;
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
     * 一个大类的披露粒度（契约的 DisclosureGranularityValue）。大类自己的配置、历史版本、提交的请求都用它。
     *
     * <p>品名以下可组合的地区只能是全国。请求里仍然认得省、地级市这两个写法，是为了带着它们提交时报专门的 3980
     * 并说清原因，而不是笼统的格式错误；历史版本里也可能有它们。
     *
     * <p>整周期是这个大类单独设的值，不单独设（跟全平台默认值）的为 null，请求里不写这一项也一样。
     * 在请求里收成字符串：配成日、周这类不在选项里的写法，要报“整周期只能是旬、月、季、年”，而不是笼统的格式错误。
     */
    public record DisclosureGranularityValue(
            @NotNull @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureRegionGrain finestRegion,
            @NotNull @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureTimeGrain finestTime,
            @NotNull @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureSpecLevel specLevel,
            @NotNull @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureSubProductRegion subProductRegion,
            @Schema(types = {"string", "null"}, implementation = DisclosureWholePeriod.class) String wholePeriod) {

        static DisclosureGranularityValue of(DisclosureGranularity value) {
            return new DisclosureGranularityValue(value.finestRegion(), value.finestTime(), value.specLevel(),
                    value.subProductRegion(), value.wholePeriod() == null ? null : value.wholePeriod().name());
        }

        /** 变更单里的写法；对不对由参数中心登记的变更类型查。 */
        String toContent() {
            return "{\"finestRegion\":\"" + finestRegion.name() + "\",\"finestTime\":\"" + finestTime.name()
                    + "\",\"specLevel\":\"" + specLevel.name() + "\",\"subProductRegion\":\""
                    + subProductRegion.name() + "\",\"wholePeriod\":" + (wholePeriod == null ? "null"
                            : "\"" + wholePeriod.replace("\\", "\\\\").replace("\"", "\\\"") + "\"") + "}";
        }
    }

    /**
     * 一个大类实际执行的披露粒度（契约的 DisclosureGranularityEffective）：自己的配置和全平台参数合并以后的结果，
     * 五项都有值。品名以下可组合的地区一定是全国；整周期是实际执行的那个。
     */
    public record DisclosureGranularityEffective(
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureRegionGrain finestRegion,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureTimeGrain finestTime,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureSpecLevel specLevel,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureSubProductRegion subProductRegion,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureWholePeriod wholePeriod) {

        static DisclosureGranularityEffective of(DisclosureGranularity effective) {
            return new DisclosureGranularityEffective(effective.finestRegion(), effective.finestTime(),
                    effective.specLevel(), effective.subProductRegion(), effective.wholePeriod());
        }
    }

    /**
     * 一个大类“品名以下查询的整周期”的两层取值（契约的 DisclosureWholePeriodStatus）：
     * 是否单独设、单独设的值、全平台默认值、实际执行的值，以及实际执行的是按哪一条定的。
     */
    public record DisclosureWholePeriodStatus(
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean ownSet,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) DisclosureWholePeriod own,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureWholePeriod defaultValue,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureWholePeriod effective,
            @Schema(requiredMode = RequiredMode.REQUIRED) String effectiveLabel,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureWholePeriods.Basis basis,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean ownFinerThanDefault) {

        static DisclosureWholePeriodStatus of(DisclosureGranularitySnapshot snapshot, String categoryCode) {
            DisclosureGranularity configured = snapshot.configured(categoryCode).granularity();
            DisclosureWholePeriod executed = snapshot.effective(categoryCode).wholePeriod();
            return new DisclosureWholePeriodStatus(configured.wholePeriodSet(), configured.wholePeriod(),
                    snapshot.defaultWholePeriod(), executed, executed.label(),
                    DisclosureWholePeriods.basis(snapshot, categoryCode),
                    configured.wholePeriodFinerThan(snapshot.defaultWholePeriod()));
        }
    }

    /**
     * 全平台默认值在途的变更（契约的 DisclosureWholePeriodDefaultInFlight）。在参数中心里复核、撤回、撤销。
     * impact 是提交时存在变更单上的受影响清单：已单独设、比新默认值更细的大类，默认值生效时随着变粗。
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DisclosureWholePeriodDefaultInFlight(
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) ParamChangeStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) ChangeDirection direction,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureWholePeriod value,
            @Schema(requiredMode = RequiredMode.REQUIRED) String valueLabel,
            OffsetDateTime effectiveAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean submittedByMe,
            ParamChangeImpactDto impact) {

        static DisclosureWholePeriodDefaultInFlight of(ChangeView view) {
            if (view == null) {
                return null;
            }
            ParamChange change = view.change();
            DisclosureWholePeriod value = DisclosureWholePeriods.parse(change.afterValue());
            return new DisclosureWholePeriodDefaultInFlight(Long.toString(change.changeId()), change.changeNo(),
                    change.status(), change.direction(), value, value.label(), toApi(change.effectiveAt()),
                    view.submittedByMe(), ParamChangeImpactDto.of(change.impact()));
        }
    }

    /**
     * “品名以下查询的整周期”的全平台默认值（契约的 DisclosureWholePeriodDefault）。
     * 它是平台参数 disclosure.wholePeriod，修改走参数中心（防反推参数页），这里只读。
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DisclosureWholePeriodDefault(
            @Schema(requiredMode = RequiredMode.REQUIRED) String paramCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureWholePeriod value,
            @Schema(requiredMode = RequiredMode.REQUIRED) String label,
            DisclosureWholePeriodDefaultInFlight inFlight) {
    }

    /**
     * 默认值改成另一档以后一个大类的变化（契约的 DisclosureWholePeriodImpactItem）。
     * overridden 的大类单独设的值在默认值生效时随着改成新默认值（ownAfter），仍算单独设。
     */
    public record DisclosureWholePeriodImpactItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryName,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean categoryEnabled,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean ownSet,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) DisclosureWholePeriod own,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) DisclosureWholePeriod ownAfter,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureWholePeriod effectiveBefore,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureWholePeriod effectiveAfter,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean changed,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean overridden) {

        static DisclosureWholePeriodImpactItem of(DisclosureCategory category, DisclosureWholePeriods.ImpactRow row,
                DisclosureWholePeriod candidate) {
            return new DisclosureWholePeriodImpactItem(category.code(), category.name(), category.enabled(),
                    row.own() != null, row.own(), row.ownAfter(candidate), row.before(), row.after(),
                    row.changed(), row.overridden());
        }
    }

    /**
     * 全平台默认值改成另一档的预览（契约的 DisclosureWholePeriodImpact）。只算不存，看到的是查的那一刻的情况；
     * 提交默认值变更时存进变更单的受影响清单另由参数中心算（{@code ParamChange.impact}）。
     */
    public record DisclosureWholePeriodImpact(
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureWholePeriod currentDefault,
            @Schema(requiredMode = RequiredMode.REQUIRED) String currentDefaultLabel,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureWholePeriod newDefault,
            @Schema(requiredMode = RequiredMode.REQUIRED) String newDefaultLabel,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) ChangeDirection direction,
            @Schema(requiredMode = RequiredMode.REQUIRED) int changedCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) int overriddenCount,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DisclosureWholePeriodImpactItem> items) {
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
                    // 在途的变更可能是 2026-12 以前提交的（带着省、地级市），要读得出来；它过不了复核
                    DisclosureGranularityValue.of(DisclosureGranularityCodec.parseStored(change.afterValue())),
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
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureGranularityEffective effective,
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureWholePeriodStatus wholePeriodStatus,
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

    /**
     * 五项各自可选的取值，从细到粗（契约的 DisclosureGranularityOptions）。
     * 品名以下可组合的地区只有全国一个选项；整周期四档之外还可以不单独设（提交时 wholePeriod 给 null），那不算一个选项。
     */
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
                Arrays.stream(DisclosureSubProductRegion.values()).filter(DisclosureSubProductRegion::selectable)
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
            @Schema(requiredMode = RequiredMode.REQUIRED) DisclosureWholePeriodDefault wholePeriodDefault,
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
            String changeNo,
            Boolean followUp) {

        /**
         * @param followUp 这一版是不是随别的变更变粗得来的；是的话 changeId、changeNo 是带着它变粗的那一条变更。
         *                 不是的不带这个字段
         */
        static DisclosureGranularityVersion of(CategoryDisclosureGranularity version, String changeNo,
                boolean followUp) {
            return new DisclosureGranularityVersion(version.versionNo(),
                    DisclosureGranularityValue.of(version.granularity()), version.granularity().describe(),
                    version.initial(), toApi(version.effectiveFrom()),
                    version.changeId() == null ? null : Long.toString(version.changeId()), changeNo,
                    followUp ? Boolean.TRUE : null);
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
