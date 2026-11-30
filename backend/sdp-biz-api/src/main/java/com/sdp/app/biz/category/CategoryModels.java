package com.sdp.app.biz.category;

import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.category.Category;
import com.sdp.masterdata.category.CategoryAdminService;
import com.sdp.masterdata.category.CategoryChangeLogEntry;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryStatus;
import com.sdp.masterdata.category.CompatRule;
import com.sdp.masterdata.category.DimensionTemplate;
import com.sdp.masterdata.category.MeasureType;
import com.sdp.masterdata.category.Product;
import com.sdp.masterdata.category.UnitConversion;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * 品类树接口的响应（契约 contracts/openapi/sdp-biz-api.yaml 里 Category 开头的结构）。
 * 契约里必有的字段标了 REQUIRED；可以是 null 的字段照样返回，值是 null。
 * 枚举的常量名就是契约里的取值（小写）。
 *
 * <p>类名都带 Category 前缀：生成接口文档时按类的短名字登记结构，和别的包里同名的类（例如地区模块的 ChangeLog）会互相顶掉。
 */
public final class CategoryModels {

    /** 业务库的会话时区。库里读出来的时间不带时区，接口输出时带上。 */
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private CategoryModels() {
    }

    /** 契约的 CategoryMeasureType。 */
    public enum CategoryMeasureCode {
        tonnage, quantity;

        static CategoryMeasureCode of(MeasureType type) {
            return type == MeasureType.TONNAGE ? tonnage : quantity;
        }
    }

    /** 契约的 CategoryStatus。 */
    public enum CategoryStatusCode {
        enabled, disabled;

        static CategoryStatusCode of(CategoryStatus status) {
            return status == CategoryStatus.ENABLED ? enabled : disabled;
        }
    }

    /** 契约的 CategoryDim2Type。 */
    public enum CategoryDim2Code {
        kg, neg_tolerance;

        static CategoryDim2Code of(Product.Dim2Type type) {
            if (type == null) {
                return null;
            }
            return type == Product.Dim2Type.KG ? kg : neg_tolerance;
        }
    }

    /** 契约的 CategoryKgBasis。 */
    public enum CategoryKgBasisCode {
        per_meter, per_piece;

        static CategoryKgBasisCode of(Product.KgBasis basis) {
            if (basis == null) {
                return null;
            }
            return basis == Product.KgBasis.PER_METER ? per_meter : per_piece;
        }
    }

    /** 契约的 CategoryDimValueKind。 */
    public enum CategoryValueKindCode {
        discrete, continuous;

        static CategoryValueKindCode of(DimensionTemplate.ValueKind kind) {
            return kind == DimensionTemplate.ValueKind.DISCRETE ? discrete : continuous;
        }
    }

    /** 契约的 CategoryCompatVerdict。 */
    public enum CategoryVerdictCode {
        legal, illegal;

        static CategoryVerdictCode of(CompatRule.Verdict verdict) {
            return verdict == CompatRule.Verdict.LEGAL ? legal : illegal;
        }
    }

    /** 契约的 CategoryCompatHandling。 */
    public enum CategoryHandlingCode {
        none, fail_row, to_mapping_queue;

        static CategoryHandlingCode of(CompatRule.Handling handling) {
            return switch (handling) {
                case NONE -> none;
                case FAIL_ROW -> fail_row;
                case TO_MAPPING_QUEUE -> to_mapping_queue;
            };
        }
    }

    /** 契约的 CategoryChangeObject。 */
    public enum CategoryChangeObjectCode {
        category, product;

        static CategoryChangeObjectCode of(CategoryChangeLogEntry.ObjectType type) {
            return type == CategoryChangeLogEntry.ObjectType.CATEGORY ? category : product;
        }
    }

    /** 契约的 CategoryChangeAction。 */
    public enum CategoryChangeActionCode {
        create, update, enable, disable, move, accept, unaccept, compat;

        static CategoryChangeActionCode of(CategoryChangeLogEntry.Action action) {
            return switch (action) {
                case CREATE -> create;
                case UPDATE -> update;
                case ENABLE -> enable;
                case DISABLE -> disable;
                case MOVE -> move;
                case ACCEPT -> accept;
                case UNACCEPT -> unaccept;
                case COMPAT -> compat;
            };
        }
    }

    /** 契约的 CategoryProduct。计量类型跟所属的大类走。 */
    public record CategoryProductItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String productId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean longTail,
            @Schema(requiredMode = RequiredMode.REQUIRED) String templateCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String templateName,
            @Schema(requiredMode = RequiredMode.REQUIRED) CategoryMeasureCode measureType,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String quantityUnit,
            @Schema(requiredMode = RequiredMode.REQUIRED) int depth,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) CategoryDim2Code dim2Type,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) CategoryKgBasisCode kgBasis,
            @Schema(requiredMode = RequiredMode.REQUIRED) CategoryStatusCode status) {

        static CategoryProductItem of(Product product, DimensionTemplate template, MeasureType measureType) {
            return new CategoryProductItem(Long.toString(product.productId()), product.name(), product.longTail(),
                    template.code(), template.name(), CategoryMeasureCode.of(measureType), product.quantityUnit(),
                    product.depth(), CategoryDim2Code.of(product.dim2Type()), CategoryKgBasisCode.of(product.kgBasis()),
                    CategoryStatusCode.of(product.status()));
        }
    }

    /** 契约的 Category。 */
    public record CategoryItem(
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel,
            @Schema(requiredMode = RequiredMode.REQUIRED) CategoryMeasureCode measureType,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean accepted,
            @Schema(requiredMode = RequiredMode.REQUIRED) CategoryStatusCode status,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer depth,
            @Schema(requiredMode = RequiredMode.REQUIRED) int targetDepth,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> templateCodes,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<CategoryProductItem> products,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"number", "null"}) BigDecimal mappingRate,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"integer", "null"}) Integer mappingBacklog,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"number", "null"}) BigDecimal otherShare) {

        static CategoryItem of(CategoryDirectory.CategoryNode node) {
            Category category = node.category();
            // 映射率、待映射积压、“其他品名”占比要等映射（M2）做出来以后才有，现在都是 null
            return new CategoryItem(Long.toString(category.categoryId()), category.code(), category.name(),
                    category.steel(), CategoryMeasureCode.of(category.measureType()), category.accepted(),
                    CategoryStatusCode.of(category.status()), node.depth().orElse(null), category.targetDepth(),
                    node.templateCodes(), node.products().stream()
                            .map(p -> CategoryProductItem.of(p.product(), p.template(), category.measureType()))
                            .toList(),
                    null, null, null);
        }
    }

    /** 契约的 CategoryTree。 */
    public record CategoryTreeView(@Schema(requiredMode = RequiredMode.REQUIRED) List<CategoryItem> categories) {

        static CategoryTreeView of(CategoryDirectory.CategoryTree tree) {
            return new CategoryTreeView(tree.categories().stream().map(CategoryItem::of).toList());
        }
    }

    /** 契约的 CategoryTemplateDim。 */
    public record CategoryTemplateDim(
            @Schema(requiredMode = RequiredMode.REQUIRED) int seq,
            @Schema(requiredMode = RequiredMode.REQUIRED) String dimCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) CategoryValueKindCode valueKind,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String unit,
            @Schema(requiredMode = RequiredMode.REQUIRED) String apiField,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean required,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String note) {

        static CategoryTemplateDim of(DimensionTemplate.Dim dim) {
            return new CategoryTemplateDim(dim.seq(), dim.dimCode(), dim.name(),
                    CategoryValueKindCode.of(dim.valueKind()),
                    dim.unit(), dim.apiField(), dim.required(), dim.note());
        }
    }

    /** 契约的 CategoryTemplate。 */
    public record CategoryTemplateView(
            @Schema(requiredMode = RequiredMode.REQUIRED) String templateCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<CategoryMeasureCode> measureTypes,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<CategoryTemplateDim> dims) {

        static CategoryTemplateView of(DimensionTemplate template) {
            // 五个模板都能用于按吨位计量的品名；按数量计量的只能归“其他”模板
            return new CategoryTemplateView(template.code(), template.name(),
                    template.allowsQuantity() ? List.of(CategoryMeasureCode.tonnage, CategoryMeasureCode.quantity)
                            : List.of(CategoryMeasureCode.tonnage),
                    template.dims().stream().map(CategoryTemplateDim::of).toList());
        }
    }

    /** 契约的 CategoryTemplateList。 */
    public record CategoryTemplateList(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<CategoryTemplateView> templates) {

        static CategoryTemplateList of(List<DimensionTemplate> templates) {
            return new CategoryTemplateList(templates.stream().map(CategoryTemplateView::of).toList());
        }
    }

    /** 契约的 CategoryUnitConversion。 */
    public record CategoryConversion(
            @Schema(requiredMode = RequiredMode.REQUIRED) String uploadUnit,
            @Schema(requiredMode = RequiredMode.REQUIRED) BigDecimal factor) {

        static CategoryConversion of(UnitConversion conversion) {
            return new CategoryConversion(conversion.uploadUnit(), conversion.factor());
        }
    }

    /** 契约的 CategoryCompatRule。 */
    public record CategoryCompat(
            @Schema(requiredMode = RequiredMode.REQUIRED) String ruleId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String materialCode,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String specRange,
            @Schema(requiredMode = RequiredMode.REQUIRED) CategoryVerdictCode verdict,
            @Schema(requiredMode = RequiredMode.REQUIRED) CategoryHandlingCode handling) {

        static CategoryCompat of(CompatRule rule) {
            return new CategoryCompat(Long.toString(rule.compatId()), rule.materialCode(), rule.specRange(),
                    CategoryVerdictCode.of(rule.verdict()), CategoryHandlingCode.of(rule.handling()));
        }
    }

    /** 契约的 CategoryProductDetail。 */
    public record CategoryProductDetail(
            @Schema(requiredMode = RequiredMode.REQUIRED) CategoryProductItem product,
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryCode,
            @Schema(requiredMode = RequiredMode.REQUIRED) String categoryName,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean steel,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean accepted,
            @Schema(requiredMode = RequiredMode.REQUIRED) CategoryTemplateView template,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<CategoryConversion> unitConversions,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<CategoryCompat> compatRules) {

        static CategoryProductDetail of(CategoryAdminService.ProductDetail detail) {
            Category category = detail.info().category();
            return new CategoryProductDetail(
                    CategoryProductItem.of(detail.info().product(), detail.info().template(), category.measureType()),
                    Long.toString(category.categoryId()), category.code(), category.name(), category.steel(),
                    category.accepted(), CategoryTemplateView.of(detail.info().template()),
                    detail.conversions().stream().map(CategoryConversion::of).toList(),
                    detail.compatRules().stream().map(CategoryCompat::of).toList());
        }
    }

    /** 契约的 CategoryChangeLog。 */
    public record CategoryChangeLog(
            @Schema(requiredMode = RequiredMode.REQUIRED) String logId,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime occurredAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) String operatorName,
            @Schema(requiredMode = RequiredMode.REQUIRED) CategoryChangeObjectCode objectType,
            @Schema(requiredMode = RequiredMode.REQUIRED) String objectId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String objectName,
            @Schema(requiredMode = RequiredMode.REQUIRED) CategoryChangeActionCode action,
            @Schema(requiredMode = RequiredMode.REQUIRED) String content,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String impact,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String changeRef) {

        static CategoryChangeLog of(CategoryChangeLogEntry entry) {
            return new CategoryChangeLog(Long.toString(entry.logId()),
                    entry.occurredAt().atZone(ZONE).toOffsetDateTime(),
                    entry.operatorName(), CategoryChangeObjectCode.of(entry.objectType()), entry.objectId(),
                    entry.objectName(), CategoryChangeActionCode.of(entry.action()), entry.content(), entry.impact(),
                    entry.changeRef());
        }
    }

    /** 契约的 CategoryChangeLogPage。 */
    public record CategoryChangeLogPage(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<CategoryChangeLog> items,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String nextCursor) {

        static CategoryChangeLogPage of(KeysetPage<CategoryChangeLogEntry> page) {
            return new CategoryChangeLogPage(page.items().stream().map(CategoryChangeLog::of).toList(),
                    page.nextCursor());
        }
    }
}
