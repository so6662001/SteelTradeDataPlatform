package com.sdp.app.downstream.uploadsetting;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.access.AccessEnv;
import com.sdp.access.AccessTime;
import com.sdp.access.setting.SpecWriting;
import com.sdp.access.setting.SpecWritingDeclaration;
import com.sdp.access.setting.SpecWritingProduct;
import com.sdp.access.setting.SpecWritingService.Current;
import com.sdp.access.setting.SpecWritingService.Overview;
import com.sdp.common.paging.KeysetPage;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 下游经销端“规格写法声明”的接口收的和返回的内容（契约里 UploadSettingSpecWriting 开头的结构），和把模块里的对象转成它们的办法。
 *
 * <p>标识转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回。声明的取值直接用模块里的枚举：
 * 模块里加了取值而契约没跟上，契约一致性测试会失败。操作人只给姓名，不给用户标识。
 */
final class DownstreamSpecWritingViews {

    private DownstreamSpecWritingViews() {
    }

    /** 契约的 UploadSettingSpecWritingChangeStatus。保存即生效（业务方 2026-12-01 确认），所以只有已生效这一种。 */
    enum SpecWritingChangeStatus {
        EFFECTIVE
    }

    /** 契约的 UploadSettingSpecWritingItem。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record SpecWritingItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String productId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String productName,
            @Schema(requiredMode = RequiredMode.REQUIRED) SpecWriting writing,
            OffsetDateTime effectiveAt) {

        static SpecWritingItem of(Current current) {
            return new SpecWritingItem(String.valueOf(current.product().productId()),
                    current.product().productName(), current.writing(), AccessTime.offset(current.effectiveAt()));
        }
    }

    /** 契约的 UploadSettingSpecWritingList。 */
    record SpecWritingListView(
            @Schema(requiredMode = RequiredMode.REQUIRED) AccessEnv env,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<SpecWritingItem> items,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean canChange) {

        static SpecWritingListView of(Overview overview) {
            return new SpecWritingListView(overview.env(),
                    overview.items().stream().map(SpecWritingItem::of).toList(), overview.canChange());
        }
    }

    /** 契约的 UploadSettingSpecWritingChangeRequest。品名写得对不对由模块拒绝（3950）。 */
    record SpecWritingChangeRequest(@NotNull AccessEnv env,
            @NotEmpty @Size(max = 2) List<@NotNull String> productIds, @NotNull SpecWriting writing) {
    }

    /** 契约的 UploadSettingSpecWritingChange。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record SpecWritingChangeItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String changeId,
            @Schema(requiredMode = RequiredMode.REQUIRED) AccessEnv env,
            @Schema(requiredMode = RequiredMode.REQUIRED) String productId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String productName,
            @Schema(requiredMode = RequiredMode.REQUIRED) SpecWriting fromWriting,
            @Schema(requiredMode = RequiredMode.REQUIRED) SpecWriting toWriting,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime effectiveAt,
            String operatorName,
            @Schema(requiredMode = RequiredMode.REQUIRED) SpecWritingChangeStatus status) {

        static SpecWritingChangeItem of(SpecWritingDeclaration each) {
            // 表里只有焊管、镀锌管的行；万一认不出，名称用标识顶上，不让整页出错
            String name = SpecWritingProduct.of(each.productId()).map(SpecWritingProduct::productName)
                    .orElse(String.valueOf(each.productId()));
            return new SpecWritingChangeItem(String.valueOf(each.declarationId()), each.env(),
                    String.valueOf(each.productId()), name, each.fromWriting(), each.toWriting(),
                    AccessTime.offset(each.effectiveAt()), each.changedByName(), SpecWritingChangeStatus.EFFECTIVE);
        }
    }

    /** 契约的 UploadSettingSpecWritingChangePage。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record SpecWritingChangePageView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<SpecWritingChangeItem> items,
            String nextCursor) {

        static SpecWritingChangePageView of(KeysetPage<SpecWritingDeclaration> page) {
            return new SpecWritingChangePageView(page.items().stream().map(SpecWritingChangeItem::of).toList(),
                    page.nextCursor());
        }
    }
}
