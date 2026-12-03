package com.sdp.engine.admission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.engine.admission.rule.ForbiddenDimensions;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * PRD 08 第 1.4 节里“不提供”的形态：企业维度（PV-20）、排除筛选（PV-21）、带动属性维度（PV-68、PV-104）、
 * 上传粒度维度（PV-60）。作行、作列、作筛选都要拒绝。
 */
class QueryShapeParserTest {

    static void assertRejected(Shapes shapes, QueryRejectReason reason) {
        assertThatThrownBy(shapes::shape).isInstanceOfSatisfying(QueryRejectedException.class, e -> {
            assertThat(e.reason()).isEqualTo(reason);
            // 按参数不合法拒绝，不新增错误码
            assertThat(e.errorCode()).isEqualTo(CommonErrorCode.INVALID_FIELD_FORMAT);
            assertThat(e.getMessage()).isEqualTo(reason.message());
        });
    }

    @Test
    void recognisedShapeIsKeptAsRequested() {
        QueryShape shape = Shapes.query().rows("PROVINCE", "TIME").cols("CATEGORY", "MEASURE")
                .filter("CATEGORY", "PIPE", "PIPE", " CONSTRUCTION_STEEL ").filter("BRAND", "OWN")
                .range("2026-11-01", "2026-11-23").grain("DAY").shape();

        assertThat(shape.rows()).containsExactly(QueryDim.PROVINCE, QueryDim.TIME);
        assertThat(shape.cols()).containsExactly(QueryDim.CATEGORY, QueryDim.MEASURE);
        assertThat(shape.members(QueryDim.CATEGORY)).containsExactly("PIPE", "CONSTRUCTION_STEEL");
        assertThat(shape.members(QueryDim.BRAND)).containsExactly("OWN");
        assertThat(shape.timeGrain()).isEqualTo(QueryTimeGrain.DAY);
        assertThat(shape.usesSubProduct()).isFalse();
        assertThat(shape.usesProduct()).isFalse();
        assertThat(shape.subNationalRegions()).containsExactly(QueryDim.PROVINCE);
    }

    @Test
    void timeGrainIsDroppedWhenNotExpandedByTime() {
        assertThat(Shapes.query().rows("CATEGORY").grain("MONTH").shape().timeGrain()).isNull();
        assertThat(Shapes.query().rows("CATEGORY").shape().byTime()).isFalse();
    }

    // ---- 企业维度 PV-20

    @ParameterizedTest
    @ValueSource(strings = {"ENTERPRISE", "ENTERPRISE_ID", "ENTERPRISE_NAME", "enterprise", "DEALER", "DEALER_ID",
            "COMPANY", "COMPANY_NAME", "POOL_MEMBER", "DISTRIBUTOR", "TOP_ENTERPRISE_RANK", "CUSTOMER"})
    void enterpriseDimensionIsRejectedAsRowColumnAndFilter(String code) {
        assertRejected(Shapes.query().rows(code), QueryRejectReason.ENTERPRISE_DIMENSION);
        assertRejected(Shapes.query().cols(code), QueryRejectReason.ENTERPRISE_DIMENSION);
        assertRejected(Shapes.query().filter(code, "9705001"), QueryRejectReason.ENTERPRISE_DIMENSION);
        // 企业排除：排除筛选落在企业上，同样拒绝
        assertRejected(Shapes.query().filterMode(code, "EXCLUDE", "9705001"), QueryRejectReason.ENTERPRISE_DIMENSION);
    }

    // ---- 带动属性 PV-68、PV-104：是否协议户、是否达标、接入状态、邀请批次、协议年度、是否无库存经营

    @ParameterizedTest
    @ValueSource(strings = {"AGREEMENT_HOLDER", "TARGET_MET", "ACCESS_STATUS", "INVITE_BATCH", "AGREEMENT_YEAR",
            "NO_STOCK_OPERATION", "IS_AGREEMENT_HOLDER", "IS_TARGET_MET", "NO_STOCK", "agreement_year"})
    void driveAttributeIsRejectedAsRowColumnAndFilter(String code) {
        assertRejected(Shapes.query().rows(code), QueryRejectReason.DRIVE_ATTRIBUTE_DIMENSION);
        assertRejected(Shapes.query().cols(code), QueryRejectReason.DRIVE_ATTRIBUTE_DIMENSION);
        assertRejected(Shapes.query().filter(code, "Y"), QueryRejectReason.DRIVE_ATTRIBUTE_DIMENSION);
    }

    // ---- 上传粒度 PV-60

    @ParameterizedTest
    @ValueSource(strings = {"UPLOAD_GRANULARITY", "UPLOAD_MODE", "SOURCE_GRANULARITY", "upload_granularity"})
    void uploadGranularityIsRejectedAsRowColumnAndFilter(String code) {
        assertRejected(Shapes.query().rows(code), QueryRejectReason.UPLOAD_GRANULARITY_DIMENSION);
        assertRejected(Shapes.query().cols(code), QueryRejectReason.UPLOAD_GRANULARITY_DIMENSION);
        assertRejected(Shapes.query().filter(code, "ROW"), QueryRejectReason.UPLOAD_GRANULARITY_DIMENSION);
    }

    @ParameterizedTest
    @ValueSource(strings = {"WAREHOUSE", "WAREHOUSE_TYPE", "SOURCE_SYSTEM", "", " ", "province", "Province",
            "PRODUCT;DROP", "SPEC_BAND", "COUNTY"})
    void anythingOutsideTheListIsRejected(String code) {
        assertRejected(Shapes.query().rows(code), QueryRejectReason.UNKNOWN_DIMENSION);
        assertRejected(Shapes.query().filter(code, "X"), QueryRejectReason.UNKNOWN_DIMENSION);
    }

    @Test
    void nullsInTheRequestAreRejectedNotCrashed() {
        QueryShapeRequest request = new QueryShapeRequest(QueryExit.EXPORT, java.util.Arrays.asList((String) null),
                List.of(), List.of(), Shapes.query().request().from(), Shapes.query().request().to(), null);
        assertThatThrownBy(() -> QueryShapeParser.parse(request)).isInstanceOfSatisfying(
                QueryRejectedException.class,
                e -> assertThat(e.reason()).isEqualTo(QueryRejectReason.UNKNOWN_DIMENSION));

        QueryShapeRequest nullMember = new QueryShapeRequest(QueryExit.EXPORT, List.of(), List.of(),
                List.of(new QueryShapeRequest.Filter("PROVINCE", null, java.util.Arrays.asList("110000", null))),
                request.from(), request.to(), null);
        assertThatThrownBy(() -> QueryShapeParser.parse(nullMember)).isInstanceOfSatisfying(
                QueryRejectedException.class,
                e -> assertThat(e.reason()).isEqualTo(QueryRejectReason.FILTER_MEMBERS_INVALID));

        QueryShapeRequest nullFilter = new QueryShapeRequest(QueryExit.EXPORT, List.of(), List.of(),
                java.util.Arrays.asList((QueryShapeRequest.Filter) null), request.from(), request.to(), null);
        assertThatThrownBy(() -> QueryShapeParser.parse(nullFilter)).isInstanceOfSatisfying(
                QueryRejectedException.class,
                e -> assertThat(e.reason()).isEqualTo(QueryRejectReason.FILTER_MEMBERS_INVALID));
    }

    /** 守住清单：可用的维度里不许混进企业、带动属性、上传粒度。 */
    @ParameterizedTest
    @EnumSource(QueryDim.class)
    void noListedDimensionIsAForbiddenOne(QueryDim dim) {
        assertThat(ForbiddenDimensions.reasonFor(dim.name())).isEmpty();
        assertThat(Set.of("CATEGORY", "PRODUCT", "MATERIAL", "SPEC", "THICKNESS", "WIDTH", "WALL_THICKNESS", "DIM2",
                "NATION", "PROVINCE", "CITY", "SALES_REGION", "TIME", "BRAND", "MEASURE")).contains(dim.name());
    }

    // ---- 排除筛选 PV-21

    @ParameterizedTest
    @ValueSource(strings = {"EXCLUDE", "exclude", "NOT_IN", "NOT", "NE", "!=", "<>", "EXCEPT"})
    void excludeFilterIsRejected(String mode) {
        assertRejected(Shapes.query().filterMode("PROVINCE", mode, "110000"), QueryRejectReason.EXCLUDE_FILTER);
        assertRejected(Shapes.query().filterMode("CATEGORY", mode, "PIPE"), QueryRejectReason.EXCLUDE_FILTER);
        assertRejected(Shapes.query().filterMode("SPEC", mode, "20"), QueryRejectReason.EXCLUDE_FILTER);
    }

    @ParameterizedTest
    @ValueSource(strings = {"RANGE", "BETWEEN", "LIKE", "GT", "include", "", "ALL_BUT"})
    void onlyMultiSelectIncludeIsAccepted(String mode) {
        assertRejected(Shapes.query().filterMode("PROVINCE", mode, "110000"),
                QueryRejectReason.FILTER_MODE_UNSUPPORTED);
    }

    @Test
    void missingModeMeansInclude() {
        assertThat(Shapes.query().filterMode("PROVINCE", null, "110000").shape().members(QueryDim.PROVINCE))
                .containsExactly("110000");
    }

    // ---- 写法

    @Test
    void filterNeedsAtLeastOneNonBlankMember() {
        assertRejected(Shapes.query().filter("PROVINCE"), QueryRejectReason.FILTER_MEMBERS_INVALID);
        assertRejected(Shapes.query().filter("PROVINCE", " "), QueryRejectReason.FILTER_MEMBERS_INVALID);
    }

    @Test
    void nationTimeAndMeasureCannotBeFiltered() {
        assertRejected(Shapes.query().filter("NATION", "CN"), QueryRejectReason.DIMENSION_NOT_FILTERABLE);
        assertRejected(Shapes.query().filter("TIME", "2026-11-23"), QueryRejectReason.DIMENSION_NOT_FILTERABLE);
        assertRejected(Shapes.query().filter("MEASURE", "SALES"), QueryRejectReason.DIMENSION_NOT_FILTERABLE);
    }

    @Test
    void sameDimensionTwiceIsRejected() {
        assertRejected(Shapes.query().rows("PROVINCE", "PROVINCE"), QueryRejectReason.DIMENSION_DUPLICATED);
        assertRejected(Shapes.query().rows("PROVINCE").cols("PROVINCE"), QueryRejectReason.DIMENSION_DUPLICATED);
        // 同一个维度设两组条件：两组一并一差就是变相的排除
        assertRejected(Shapes.query().filter("PROVINCE", "110000").filter("PROVINCE", "120000"),
                QueryRejectReason.DIMENSION_DUPLICATED);
    }

    @Test
    void brandOnlyHasOwnAndOther() {
        assertThat(Shapes.query().filter("BRAND", "OWN", "OTHER").shape().members(QueryDim.BRAND))
                .containsExactly("OWN", "OTHER");
        assertRejected(Shapes.query().filter("BRAND", "某某钢铁"), QueryRejectReason.BRAND_MEMBER_INVALID);
        assertRejected(Shapes.query().filter("BRAND", "OWN", "9705001"), QueryRejectReason.BRAND_MEMBER_INVALID);
    }

    @Test
    void timeRangeMustBeCompleteAndOrdered() {
        assertRejected(Shapes.query().range(null, "2026-11-30"), QueryRejectReason.TIME_RANGE_INVALID);
        assertRejected(Shapes.query().range("2026-11-01", null), QueryRejectReason.TIME_RANGE_INVALID);
        assertRejected(Shapes.query().range("2026-11-30", "2026-11-01"), QueryRejectReason.TIME_RANGE_INVALID);
        assertThat(Shapes.query().range("2026-11-30", "2026-11-30").shape().from()).isEqualTo(
                Shapes.query().range("2026-11-30", "2026-11-30").shape().to());
    }

    @Test
    void expandingByTimeNeedsAKnownGrain() {
        assertRejected(Shapes.query().rows("TIME"), QueryRejectReason.TIME_GRAIN_INVALID);
        assertRejected(Shapes.query().rows("TIME").grain("HOUR"), QueryRejectReason.TIME_GRAIN_INVALID);
        assertRejected(Shapes.query().rows("CATEGORY").grain("HOUR"), QueryRejectReason.TIME_GRAIN_INVALID);
    }

    @Test
    void messagesCarryNoNumbers() {
        for (QueryRejectReason reason : QueryRejectReason.values()) {
            assertThat(reason.message()).as(reason.name()).isNotBlank().doesNotContainPattern("[0-9]");
        }
    }
}
