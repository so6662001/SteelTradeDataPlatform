package com.sdp.app.upstream.qualification;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.qualification.ApplicationBrand;
import com.sdp.enterprise.qualification.ApplicationCategory;
import com.sdp.enterprise.qualification.ApplicationMaterial;
import com.sdp.enterprise.qualification.ApplicationStatus;
import com.sdp.enterprise.qualification.ApplicationType;
import com.sdp.enterprise.qualification.ApplicationView;
import com.sdp.enterprise.qualification.BrandProofType;
import com.sdp.enterprise.qualification.CategoryDecision;
import com.sdp.enterprise.qualification.MaterialItem;
import com.sdp.enterprise.qualification.MaterialRequirement;
import com.sdp.enterprise.qualification.MaterialScope;
import com.sdp.enterprise.qualification.MaterialVerdict;
import com.sdp.enterprise.qualification.MillQualification;
import com.sdp.enterprise.qualification.QualificationActor;
import com.sdp.enterprise.qualification.QualificationApplication;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.CategoryOption;
import com.sdp.enterprise.qualification.QualificationCategoryLookup.ProductOption;
import com.sdp.enterprise.qualification.QualificationMaterial;
import com.sdp.enterprise.qualification.QualificationOptions;
import com.sdp.enterprise.qualification.QualificationProperties;
import com.sdp.enterprise.qualification.QualificationStatus;
import com.sdp.enterprise.qualification.QualificationSubmission;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredBrand;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredCategory;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredMaterial;
import com.sdp.enterprise.qualification.QualificationView;
import com.sdp.enterprise.qualification.QualificationView.SubmitKind;
import com.sdp.enterprise.qualification.RecordStep;
import com.sdp.enterprise.qualification.RegisteredCategory;
import com.sdp.enterprise.qualification.ReviewRecord;
import com.sdp.enterprise.qualification.ReviewResult;
import com.sdp.enterprise.qualification.SuspendReason;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * 厂家资格认证接口的请求和返回（契约 sdp-upstream-api.yaml 里 Qualification 开头的结构），和把模块里的对象转成它们的办法。
 *
 * <p>标识一律转成字符串，时间带上东八区的偏移；可以没有的字段取不到时不返回。给企业看的内容里没有审核人的姓名、
 * 四项审核内容的结论、别的厂家的名称这些运营侧的内容。枚举直接用模块里的：模块里加了取值而契约没跟上，契约一致性测试会失败。
 */
final class UpstreamQualificationViews {

    /** 一次提交里各种清单最多多少项：挡住离谱的请求，真正的规则在模块里。 */
    private static final int MAX_LIST = 500;
    private static final int MAX_ID_LENGTH = 19;

    private UpstreamQualificationViews() {
    }

    private static OffsetDateTime time(LocalDateTime value) {
        return value == null ? null : EnterpriseTime.withOffset(value);
    }

    /** 标识在接口上是字符串（前端的数字装不下 64 位整数）。不是正整数的按参数格式错误拒绝。 */
    static long idOf(String text, String name) {
        if (text != null && !text.isEmpty() && text.length() <= MAX_ID_LENGTH
                && text.chars().allMatch(c -> c >= '0' && c <= '9')) {
            try {
                long id = Long.parseLong(text);
                if (id > 0) {
                    return id;
                }
            } catch (NumberFormatException e) {
                // 19 位而超出范围的，落到下面按格式错误处理
            }
        }
        throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT,
                CommonErrorCode.INVALID_FIELD_FORMAT.message() + "：" + name);
    }

    private static List<Long> idsOf(List<String> texts, String name) {
        return texts == null ? List.of() : texts.stream().map(text -> idOf(text, name)).toList();
    }

    /** 契约的 QualificationProduct。 */
    record QualificationProductView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String productId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean enabled) {

        static QualificationProductView of(ProductOption product) {
            return new QualificationProductView(Long.toString(product.productId()), product.name(), product.enabled());
        }

        /** 按标识从大类里找品名；品类树里已经没有的，名称就是标识本身。 */
        static List<QualificationProductView> of(CategoryOption category, List<Long> productIds) {
            return productIds.stream().map(id -> {
                ProductOption found = category == null ? null : category.product(id).orElse(null);
                return found == null ? new QualificationProductView(Long.toString(id), Long.toString(id), false)
                        : of(found);
            }).toList();
        }
    }

    /** 契约的 QualificationCategoryOption。 */
    record QualificationCategoryOptionView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean accepted,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationProductView> products) {

        static QualificationCategoryOptionView of(CategoryOption category) {
            return new QualificationCategoryOptionView(category.code(), category.name(), category.steel(),
                    category.accepted(), category.products().stream().map(QualificationProductView::of).toList());
        }
    }

    /** 契约的 QualificationMaterialItem。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationMaterialItemView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String itemId,
            @Schema(requiredMode = RequiredMode.REQUIRED) MaterialScope scope,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) String checkPoint,
            @Schema(requiredMode = RequiredMode.REQUIRED) MaterialRequirement requirement,
            String groupName,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean enabled,
            @Schema(requiredMode = RequiredMode.REQUIRED) int sortNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) int rowVersion) {

        static QualificationMaterialItemView of(MaterialItem item) {
            return new QualificationMaterialItemView(Long.toString(item.itemId()), item.scope(), item.name(),
                    item.checkPoint() == null ? "" : item.checkPoint(), item.requirement(), item.groupName(),
                    item.enabled(), item.sortNo(), item.rowVersion());
        }
    }

    /** 契约的 QualificationRegisteredCategory。 */
    record QualificationRegisteredCategoryView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationProductView> products,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate validFrom,
            @Schema(requiredMode = RequiredMode.REQUIRED) LocalDate validTo) {

        static QualificationRegisteredCategoryView of(RegisteredCategory category, Map<String, CategoryOption> catalog) {
            CategoryOption known = catalog.get(category.categoryCode());
            return new QualificationRegisteredCategoryView(category.categoryCode(),
                    known == null ? category.categoryCode() : known.name(), category.steel(),
                    QualificationProductView.of(known, category.productIds()), category.validFrom(),
                    category.validTo());
        }
    }

    /** 契约的 QualificationDeclaredCategory。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationDeclaredCategoryView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean accepted,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationProductView> declaredProducts,
            CategoryDecision decision,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationProductView> verifiedProducts) {

        static QualificationDeclaredCategoryView of(ApplicationCategory category, Map<String, CategoryOption> catalog) {
            CategoryOption known = catalog.get(category.categoryCode());
            return new QualificationDeclaredCategoryView(category.categoryCode(),
                    known == null ? category.categoryCode() : known.name(), category.steel(),
                    known != null && known.accepted(),
                    QualificationProductView.of(known, category.declaredProductIds()), category.decision(),
                    QualificationProductView.of(known, category.verifiedProductIds()));
        }
    }

    /** 契约的 QualificationBrand。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationBrandView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String brandId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> categoryCodes,
            @Schema(requiredMode = RequiredMode.REQUIRED) BrandProofType proofType,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> aliases,
            Boolean linkDecision,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean registered) {

        static QualificationBrandView of(ApplicationBrand brand) {
            return new QualificationBrandView(Long.toString(brand.brandId()), brand.brandName(),
                    brand.categoryCodes(), brand.proofType(), brand.aliases(), brand.linkDecision(),
                    brand.registered());
        }
    }

    /** 契约的 QualificationApplicationMaterial。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationApplicationMaterialView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String materialId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String fileName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String contentType,
            @Schema(requiredMode = RequiredMode.REQUIRED) long sizeBytes,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime uploadedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) String itemId,
            String categoryCode,
            MaterialVerdict verdict) {

        static QualificationApplicationMaterialView of(ApplicationMaterial used) {
            QualificationMaterial file = used.material();
            return new QualificationApplicationMaterialView(Long.toString(file.materialId()), file.fileName(),
                    file.contentType(), file.sizeBytes(), time(file.uploadedAt()), Long.toString(used.itemId()),
                    used.categoryCode(), used.verdict());
        }
    }

    /** 契约的 QualificationApplication：企业看到的自己的申请。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationApplicationView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String applicationId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String applicationNo,
            @Schema(requiredMode = RequiredMode.REQUIRED) ApplicationType type,
            @Schema(requiredMode = RequiredMode.REQUIRED) ApplicationStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean hasSteel,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean hasNonSteel,
            @Schema(requiredMode = RequiredMode.REQUIRED) int submitSeq,
            @Schema(requiredMode = RequiredMode.REQUIRED) String submittedByName,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime firstSubmittedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime submittedAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationDeclaredCategoryView> categories,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationBrandView> brands,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationApplicationMaterialView> materials,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> affiliates,
            String reviewNote,
            LocalDate grantedValidTo,
            OffsetDateTime decidedAt) {

        static QualificationApplicationView of(ApplicationView view, Map<String, CategoryOption> catalog) {
            QualificationApplication application = view.application();
            return new QualificationApplicationView(Long.toString(application.applicationId()),
                    application.applicationNo(), application.type(), application.status(), application.hasSteel(),
                    application.hasNonSteel(), application.submitSeq(),
                    application.submittedByName() == null ? "" : application.submittedByName(),
                    time(application.firstSubmittedAt()), time(application.submittedAt()),
                    view.categories().stream().map(category -> QualificationDeclaredCategoryView.of(category, catalog))
                            .toList(),
                    view.brands().stream().map(QualificationBrandView::of).toList(),
                    view.materials().stream().map(QualificationApplicationMaterialView::of).toList(),
                    application.affiliates(), application.reviewNote(), application.grantedValidTo(),
                    time(application.decidedAt()));
        }
    }

    /** 契约的 QualificationRecord：企业看到的审核与变更记录，不带操作人。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationRecordView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String recordId,
            @Schema(requiredMode = RequiredMode.REQUIRED) RecordStep step,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean renewal,
            ReviewResult result,
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationStatus fromStatus,
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationStatus toStatus,
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationActor actor,
            SuspendReason reasonCode,
            String basis,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime createdAt) {

        static QualificationRecordView of(ReviewRecord record) {
            return new QualificationRecordView(Long.toString(record.recordId()), record.step(), record.renewal(),
                    record.result(), record.fromStatus() == null ? QualificationStatus.NONE : record.fromStatus(),
                    record.toStatus(), record.actor(), record.reasonCode(),
                    record.basis(), time(record.createdAt()));
        }
    }

    /** 契约的 QualificationMine。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record QualificationMineView(
            @Schema(requiredMode = RequiredMode.REQUIRED) QualificationStatus status,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean canSubmit,
            SubmitKind submitKind,
            String qualificationId,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean hasSteel,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean hasNonSteel,
            LocalDate validFrom,
            LocalDate validTo,
            Long remainingDays,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<Integer> remindDays,
            SuspendReason reasonCode,
            String statusNote,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> affiliates,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationRegisteredCategoryView> categories,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationBrandView> brands,
            QualificationApplicationView application,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationRecordView> records) {

        static QualificationMineView of(QualificationView view) {
            MillQualification qualification = view.qualification();
            return new QualificationMineView(view.status(), view.submitKind() != null, view.submitKind(),
                    qualification == null ? null : Long.toString(qualification.qualificationId()),
                    qualification != null && qualification.hasSteel(),
                    qualification != null && qualification.hasNonSteel(),
                    qualification == null ? null : qualification.validFrom(),
                    qualification == null ? null : qualification.validTo(), view.remainingDays(), view.remindDays(),
                    qualification == null ? null : qualification.reasonCode(),
                    qualification == null ? null : qualification.statusNote(),
                    qualification == null ? List.of() : qualification.affiliates(),
                    view.categories().stream()
                            .map(category -> QualificationRegisteredCategoryView.of(category, view.catalog())).toList(),
                    view.brands().stream().map(QualificationBrandView::of).toList(),
                    view.application() == null ? null
                            : QualificationApplicationView.of(view.application(), view.catalog()),
                    view.records().stream().map(QualificationRecordView::of).toList());
        }
    }

    /** 契约的 QualificationOptions。 */
    record QualificationOptionsView(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationCategoryOptionView> categories,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<QualificationMaterialItemView> items,
            @Schema(requiredMode = RequiredMode.REQUIRED) long materialMaxBytes,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> materialContentTypes) {

        static QualificationOptionsView of(QualificationOptions options, QualificationProperties properties) {
            return new QualificationOptionsView(
                    options.categories().stream().map(QualificationCategoryOptionView::of).toList(),
                    options.items().stream().map(QualificationMaterialItemView::of).toList(),
                    properties.getMaterialMaxBytes(), properties.getMaterialContentTypes().stream().sorted().toList());
        }
    }

    /** 契约的 QualificationMaterialFile。 */
    record QualificationMaterialFileView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String materialId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String fileName,
            @Schema(requiredMode = RequiredMode.REQUIRED) String contentType,
            @Schema(requiredMode = RequiredMode.REQUIRED) long sizeBytes,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime uploadedAt) {

        static QualificationMaterialFileView of(QualificationMaterial file) {
            return new QualificationMaterialFileView(Long.toString(file.materialId()), file.fileName(),
                    file.contentType(), file.sizeBytes(), time(file.uploadedAt()));
        }
    }

    /** 契约的 QualificationMaterialUploadRequest。文件大小、类型的规则在模块里；这里只把 Base64 解出来。 */
    record QualificationMaterialUploadRequest(
            @NotBlank @Size(max = 255) String fileName,
            @NotBlank @Size(max = 100) String contentType,
            @NotBlank String contentBase64) {

        byte[] content() {
            try {
                return Base64.getDecoder().decode(contentBase64.trim());
            } catch (IllegalArgumentException e) {
                throw new BizException(CommonErrorCode.INVALID_FIELD_FORMAT,
                        CommonErrorCode.INVALID_FIELD_FORMAT.message() + "：contentBase64");
            }
        }
    }

    /** 契约的 QualificationSubmitCategory。 */
    record QualificationSubmitCategory(
            @NotBlank @Size(max = 32) String categoryCode,
            @Size(max = MAX_LIST) List<@NotBlank @Size(max = MAX_ID_LENGTH) String> productIds) {
    }

    /** 契约的 QualificationSubmitBrand。 */
    record QualificationSubmitBrand(
            @NotBlank @Size(max = 100) String name,
            @Size(max = MAX_LIST) List<@NotBlank @Size(max = 32) String> categoryCodes,
            BrandProofType proofType,
            @Size(max = MAX_LIST) List<@NotBlank @Size(max = 100) String> aliases) {
    }

    /** 契约的 QualificationSubmitMaterial。 */
    record QualificationSubmitMaterial(
            @NotBlank @Size(max = MAX_ID_LENGTH) String materialId,
            @NotBlank @Size(max = MAX_ID_LENGTH) String itemId,
            @Size(max = 32) String categoryCode) {
    }

    /** 契约的 QualificationSubmitRequest。企业、提交人、时间不在请求里：都取登录态和服务器。 */
    record QualificationSubmitRequest(
            @NotEmpty @Size(max = MAX_LIST) List<@NotNull @Valid QualificationSubmitCategory> categories,
            @Size(max = MAX_LIST) List<@NotNull @Valid QualificationSubmitBrand> brands,
            @Size(max = MAX_LIST) List<@NotNull @Valid QualificationSubmitMaterial> materials,
            @Size(max = MAX_LIST) List<@NotBlank @Size(max = 200) String> affiliates,
            @NotNull Boolean committed) {

        QualificationSubmission toSubmission() {
            return new QualificationSubmission(
                    categories.stream().map(category -> new DeclaredCategory(category.categoryCode(),
                            idsOf(category.productIds(), "productIds"))).toList(),
                    brands == null ? List.of() : brands.stream().map(brand -> new DeclaredBrand(brand.name(),
                            brand.categoryCodes(), brand.proofType(), brand.aliases())).toList(),
                    materials == null ? List.of() : materials.stream().map(material -> new DeclaredMaterial(
                            idOf(material.materialId(), "materialId"), idOf(material.itemId(), "itemId"),
                            material.categoryCode())).toList(),
                    affiliates, committed);
        }
    }
}
