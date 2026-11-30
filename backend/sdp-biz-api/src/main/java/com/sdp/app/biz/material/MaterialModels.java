package com.sdp.app.biz.material;

import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.material.MaterialChangeLogEntry;
import com.sdp.masterdata.material.MaterialGradeView;
import com.sdp.masterdata.material.MaterialStatus;
import com.sdp.masterdata.mill.Brand;
import com.sdp.masterdata.mill.BrandView;
import com.sdp.masterdata.mill.Mill;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * 材质牌号、生产厂家与品牌接口的响应（契约 contracts/openapi/sdp-biz-api.yaml 里 Material、Mill 开头的结构）。
 * 契约里必有的字段标了 REQUIRED；可以是 null 的字段照样返回，值是 null。
 * 枚举的常量名就是契约里的取值（小写）。
 *
 * <p>类名都带 Material 或 Mill 前缀：生成接口文档时按类的短名字登记结构，和别的包里同名的类会互相顶掉。
 */
public final class MaterialModels {

    /** 业务库的会话时区。库里读出来的时间不带时区，接口输出时带上。 */
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private MaterialModels() {
    }

    /** 契约的 MaterialStatus。 */
    public enum MaterialStatusCode {
        enabled, disabled;

        static MaterialStatusCode of(MaterialStatus status) {
            return status == MaterialStatus.ENABLED ? enabled : disabled;
        }
    }

    /** 契约的 MaterialChangeObject。 */
    public enum MaterialChangeObjectCode {
        grade, mill, brand;

        static MaterialChangeObjectCode of(MaterialChangeLogEntry.ObjectType type) {
            return switch (type) {
                case GRADE -> grade;
                case MILL -> mill;
                case BRAND -> brand;
            };
        }
    }

    /** 契约的 MaterialChangeAction。 */
    public enum MaterialChangeActionCode {
        create, update, enable, disable, alias, link, unlink;

        static MaterialChangeActionCode of(MaterialChangeLogEntry.Action action) {
            return switch (action) {
                case CREATE -> create;
                case UPDATE -> update;
                case ENABLE -> enable;
                case DISABLE -> disable;
                case ALIAS -> alias;
                case LINK -> link;
                case UNLINK -> unlink;
            };
        }
    }

    /** 契约的 MaterialGrade。 */
    public record MaterialGrade(
            @Schema(requiredMode = RequiredMode.REQUIRED) String gradeId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String code,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String steelFamily,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String standard,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String gbGrade,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String astmGrade,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String jisGrade,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String enGrade,
            @Schema(requiredMode = RequiredMode.REQUIRED) MaterialStatusCode status,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> aliases) {

        static MaterialGrade of(MaterialGradeView view) {
            com.sdp.masterdata.material.MaterialGrade g = view.grade();
            return new MaterialGrade(Long.toString(g.gradeId()), g.code(), g.steelFamily(), g.standard(), g.gbGrade(),
                    g.astmGrade(), g.jisGrade(), g.enGrade(), MaterialStatusCode.of(g.status()), view.aliases());
        }
    }

    /** 契约的 MaterialGradePage。 */
    public record MaterialGradePage(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<MaterialGrade> items,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String nextCursor) {

        static MaterialGradePage of(KeysetPage<MaterialGradeView> page) {
            return new MaterialGradePage(page.items().stream().map(MaterialGrade::of).toList(), page.nextCursor());
        }
    }

    /** 契约的 MaterialGradeList。 */
    public record MaterialGradeList(@Schema(requiredMode = RequiredMode.REQUIRED) List<MaterialGrade> items) {

        static MaterialGradeList of(List<MaterialGradeView> views) {
            return new MaterialGradeList(views.stream().map(MaterialGrade::of).toList());
        }
    }

    /** 契约的 MillBrand。 */
    public record MillBrand(
            @Schema(requiredMode = RequiredMode.REQUIRED) String brandId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) boolean standardValue,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String millId,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String millName,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String groupName,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> aliases,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<String> categoryCodes,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String ownerEnterpriseId,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String ownerName,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String ownerBasis,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String linkNote,
            @Schema(requiredMode = RequiredMode.REQUIRED) MaterialStatusCode status,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String version) {

        /**
         * @param ownerNames 归属企业的名称，企业标识到名称；查不到的名称是 null
         */
        static MillBrand of(BrandView view, Map<Long, String> ownerNames) {
            Brand b = view.brand();
            Mill mill = view.mill();
            return new MillBrand(Long.toString(b.brandId()), b.name(), b.standardValue(),
                    mill == null ? null : Long.toString(mill.millId()), mill == null ? null : mill.name(),
                    mill == null ? null : mill.groupName(), view.aliases(), view.categoryCodes(),
                    b.ownerEnterpriseId() == null ? null : Long.toString(b.ownerEnterpriseId()),
                    b.ownerEnterpriseId() == null ? null : ownerNames.get(b.ownerEnterpriseId()), b.ownerBasis(),
                    b.linkNote(), MaterialStatusCode.of(b.status()), null);
        }
    }

    /** 契约的 MillBrandPage。 */
    public record MillBrandPage(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<MillBrand> items,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String nextCursor) {

        static MillBrandPage of(KeysetPage<BrandView> page, Map<Long, String> ownerNames) {
            return new MillBrandPage(page.items().stream().map(view -> MillBrand.of(view, ownerNames)).toList(),
                    page.nextCursor());
        }
    }

    /** 契约的 MaterialChangeLog。 */
    public record MaterialChangeLog(
            @Schema(requiredMode = RequiredMode.REQUIRED) String logId,
            @Schema(requiredMode = RequiredMode.REQUIRED) OffsetDateTime occurredAt,
            @Schema(requiredMode = RequiredMode.REQUIRED) String operatorName,
            @Schema(requiredMode = RequiredMode.REQUIRED) MaterialChangeObjectCode objectType,
            @Schema(requiredMode = RequiredMode.REQUIRED) String objectId,
            @Schema(requiredMode = RequiredMode.REQUIRED) String objectName,
            @Schema(requiredMode = RequiredMode.REQUIRED) MaterialChangeActionCode action,
            @Schema(requiredMode = RequiredMode.REQUIRED) String content,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String impact,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String changeRef) {

        static MaterialChangeLog of(MaterialChangeLogEntry entry) {
            return new MaterialChangeLog(Long.toString(entry.logId()),
                    entry.occurredAt().atZone(ZONE).toOffsetDateTime(), entry.operatorName(),
                    MaterialChangeObjectCode.of(entry.objectType()), entry.objectId(), entry.objectName(),
                    MaterialChangeActionCode.of(entry.action()), entry.content(), entry.impact(), entry.changeRef());
        }
    }

    /** 契约的 MaterialChangeLogPage。 */
    public record MaterialChangeLogPage(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<MaterialChangeLog> items,
            @Schema(requiredMode = RequiredMode.REQUIRED, types = {"string", "null"}) String nextCursor) {

        static MaterialChangeLogPage of(KeysetPage<MaterialChangeLogEntry> page) {
            return new MaterialChangeLogPage(page.items().stream().map(MaterialChangeLog::of).toList(),
                    page.nextCursor());
        }
    }
}
