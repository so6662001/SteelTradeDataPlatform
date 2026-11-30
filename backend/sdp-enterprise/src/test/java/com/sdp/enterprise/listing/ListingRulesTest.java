package com.sdp.enterprise.listing;

import static com.sdp.enterprise.EnterpriseTestKit.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.admission.CategoryAcceptance;
import com.sdp.enterprise.admission.DeclaredCategory;
import com.sdp.enterprise.admission.InMemoryAcceptedCategoryLookup;
import com.sdp.enterprise.listing.ListingBrandLookup.BrandFacts;
import com.sdp.enterprise.listing.ListingRegionLookup.Level;
import com.sdp.enterprise.listing.ListingRegionLookup.RegionFacts;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

/** 上架方式和画像的内容规则（DN-02、DN-03、DN-129、DN-130）。 */
class ListingRulesTest {

    private static final String STEEL = "CONSTRUCTION_STEEL";
    private static final String STEEL_2 = "MEDIUM_PLATE";
    private static final String NON_STEEL = "AUX_MATERIAL";
    private static final String REFUSED = "NS_CEMENT";

    private static final InMemoryAcceptedCategoryLookup CATALOG = InMemoryAcceptedCategoryLookup.prototypeCatalog();
    private static final RegionFacts PROVINCE = new RegionFacts("320000", "江苏省", Level.PROVINCE, null, true);
    private static final RegionFacts CITY = new RegionFacts("320200", "无锡市", Level.CITY, "320000", true);

    // ------------------------------------------------------------ 上架方式和名单

    @Test
    void 申请上架必须选一种在名录里的方式_不上架和没选都不行() {
        ListingRules.requireListedMode(ListingMode.REAL_NAME);
        ListingRules.requireListedMode(ListingMode.ANONYMOUS);
        ListingRules.requireListedMode(ListingMode.DESIGNATED);
        assertError(() -> ListingRules.requireListedMode(ListingMode.NONE), ListingErrorCode.LISTING_MODE_INVALID);
        assertError(() -> ListingRules.requireListedMode(null), ListingErrorCode.LISTING_MODE_INVALID);
    }

    @Test
    void 上架方式有四种_只有不上架不在名录里() {
        assertThat(ListingMode.values()).hasSize(4);
        assertThat(Arrays.stream(ListingMode.values()).filter(ListingMode::listed).toList())
                .containsExactly(ListingMode.REAL_NAME, ListingMode.ANONYMOUS, ListingMode.DESIGNATED);
    }

    @Test
    void 只对指定厂家可见_必须给名单_去掉重复_保持顺序() {
        assertThat(ListingRules.targets(ListingMode.DESIGNATED, List.of(7L, 3L, 7L, 5L))).containsExactly(7L, 3L, 5L);
        assertError(() -> ListingRules.targets(ListingMode.DESIGNATED, List.of()),
                ListingErrorCode.LISTING_TARGET_INVALID);
        assertError(() -> ListingRules.targets(ListingMode.DESIGNATED, null),
                ListingErrorCode.LISTING_TARGET_INVALID);
    }

    @Test
    void 名单里有空的或不是正数的标识_不行() {
        assertError(() -> ListingRules.targets(ListingMode.DESIGNATED, Arrays.asList(1L, null)),
                ListingErrorCode.LISTING_TARGET_INVALID);
        assertError(() -> ListingRules.targets(ListingMode.DESIGNATED, List.of(0L)),
                ListingErrorCode.LISTING_TARGET_INVALID);
        assertError(() -> ListingRules.targets(ListingMode.DESIGNATED, List.of(-3L)),
                ListingErrorCode.LISTING_TARGET_INVALID);
    }

    @Test
    void 名单最多二百家() {
        List<Long> full = LongStream.rangeClosed(1, ListingRules.MAX_TARGETS).boxed().toList();
        assertThat(ListingRules.targets(ListingMode.DESIGNATED, full)).hasSize(200);
        List<Long> tooMany = LongStream.rangeClosed(1, ListingRules.MAX_TARGETS + 1L).boxed().toList();
        assertError(() -> ListingRules.targets(ListingMode.DESIGNATED, tooMany),
                ListingErrorCode.LISTING_TARGET_INVALID);
    }

    @Test
    void 别的方式不能带名单_不带时是空的() {
        for (ListingMode mode : List.of(ListingMode.REAL_NAME, ListingMode.ANONYMOUS, ListingMode.NONE)) {
            assertThat(ListingRules.targets(mode, null)).isEmpty();
            assertThat(ListingRules.targets(mode, List.of())).isEmpty();
            assertError(() -> ListingRules.targets(mode, List.of(1L)), ListingErrorCode.LISTING_TARGET_INVALID);
        }
    }

    // ------------------------------------------------------------ 经营大类

    @Test
    void 经营大类_主营排在最前面_其余保持顺序() {
        ProfileSubmission submission = submission(List.of(new DeclaredCategory(STEEL_2, false),
                new DeclaredCategory(NON_STEEL, false), new DeclaredCategory(STEEL, true)));

        List<DeclaredCategory> ordered = ListingRules.categories(submission, found(submission));

        assertThat(ordered.stream().map(DeclaredCategory::categoryCode).toList()).containsExactly(STEEL, STEEL_2,
                NON_STEEL);
        assertThat(ordered.get(0).main()).isTrue();
    }

    @Test
    void 经营大类_一个都没有_重复_不存在_不在受理范围内_都不行() {
        assertError(() -> categories(), ListingErrorCode.LISTING_CATEGORY_INVALID);
        assertError(() -> categories(new DeclaredCategory(STEEL, true), new DeclaredCategory(STEEL, false)),
                ListingErrorCode.LISTING_CATEGORY_INVALID);
        assertError(() -> categories(new DeclaredCategory("NO_SUCH", true)),
                ListingErrorCode.LISTING_CATEGORY_INVALID);
        assertError(() -> categories(new DeclaredCategory(STEEL, true), new DeclaredCategory(REFUSED, false)),
                ListingErrorCode.LISTING_CATEGORY_INVALID);
        assertError(() -> categories(new DeclaredCategory(null, true)), ListingErrorCode.LISTING_CATEGORY_INVALID);
    }

    @Test
    void 经营大类_停用的不行() {
        ProfileSubmission submission = submission(List.of(new DeclaredCategory(STEEL, true)));
        Map<String, CategoryAcceptance> disabled = Map.of(STEEL,
                new CategoryAcceptance(STEEL, "建筑钢材", true, false, false, true));

        assertError(() -> ListingRules.categories(submission, disabled), ListingErrorCode.LISTING_CATEGORY_INVALID);
    }

    @Test
    void 经营大类_最多五十个() {
        List<DeclaredCategory> many = new ArrayList<>();
        for (int i = 0; i <= ListingRules.MAX_CATEGORIES; i++) {
            many.add(new DeclaredCategory("C" + i, i == 0));
        }
        ProfileSubmission submission = submission(many);

        assertError(() -> ListingRules.categories(submission, Map.of()), ListingErrorCode.LISTING_CATEGORY_INVALID);
    }

    @Test
    void 主营大类_正好一个_没有标或者标了两个都不行() {
        assertError(() -> categories(new DeclaredCategory(STEEL, false), new DeclaredCategory(STEEL_2, false)),
                ListingErrorCode.LISTING_MAIN_CATEGORY_INVALID);
        assertError(() -> categories(new DeclaredCategory(STEEL, true), new DeclaredCategory(STEEL_2, true)),
                ListingErrorCode.LISTING_MAIN_CATEGORY_INVALID);
        assertThat(categories(new DeclaredCategory(STEEL, true))).hasSize(1);
    }

    @Test
    void 查品类用的编码_去掉空的和重复的() {
        ProfileSubmission submission = submission(Arrays.asList(new DeclaredCategory(STEEL, true), null,
                new DeclaredCategory(null, false), new DeclaredCategory(STEEL, false)));

        assertThat(ListingRules.categoryCodes(submission)).containsExactly(STEEL);
    }

    // ------------------------------------------------------------ 规模档

    @Test
    void 规模档_钢材和非钢材分开申报_申报了哪一类就必填哪一项() {
        NonSteelBand mid = new NonSteelBand(500, 2000);
        // 只有钢材
        scaleBands(SteelScaleBand.FROM_5_TO_20, null, STEEL);
        assertError(() -> scaleBands(null, null, STEEL), ListingErrorCode.LISTING_SCALE_BAND_INVALID);
        assertError(() -> scaleBands(SteelScaleBand.FROM_5_TO_20, mid, STEEL),
                ListingErrorCode.LISTING_SCALE_BAND_INVALID);
        // 只有非钢材
        scaleBands(null, mid, NON_STEEL);
        assertError(() -> scaleBands(null, null, NON_STEEL), ListingErrorCode.LISTING_SCALE_BAND_INVALID);
        assertError(() -> scaleBands(SteelScaleBand.BELOW_5, mid, NON_STEEL),
                ListingErrorCode.LISTING_SCALE_BAND_INVALID);
        // 两类都有
        scaleBands(SteelScaleBand.ABOVE_100, mid, STEEL, NON_STEEL);
        assertError(() -> scaleBands(SteelScaleBand.ABOVE_100, null, STEEL, NON_STEEL),
                ListingErrorCode.LISTING_SCALE_BAND_INVALID);
        assertError(() -> scaleBands(null, mid, STEEL, NON_STEEL), ListingErrorCode.LISTING_SCALE_BAND_INVALID);
    }

    @Test
    void 规模档_非钢材的档要和现行的某一档一模一样() {
        scaleBands(null, new NonSteelBand(0, 500), NON_STEEL);
        scaleBands(null, new NonSteelBand(2000, 10_000), NON_STEEL);
        scaleBands(null, new NonSteelBand(10_000, null), NON_STEEL);
        assertError(() -> scaleBands(null, new NonSteelBand(0, 600), NON_STEEL),
                ListingErrorCode.LISTING_SCALE_BAND_INVALID);
        assertError(() -> scaleBands(null, new NonSteelBand(500, 10_000), NON_STEEL),
                ListingErrorCode.LISTING_SCALE_BAND_INVALID);
    }

    @Test
    void 规模档_钢材固定五档() {
        assertThat(Arrays.stream(SteelScaleBand.values()).map(SteelScaleBand::label).toList()).containsExactly(
                "5 万吨以下", "5–20 万吨", "20–50 万吨", "50–100 万吨", "100 万吨以上");
    }

    // ------------------------------------------------------------ 所在地、品牌、覆盖声明、确认

    @Test
    void 所在地_要选到市_市和省都要存在而且启用() {
        ListingRules.region(CITY, PROVINCE);
        assertError(() -> ListingRules.region(null, null), ListingErrorCode.LISTING_REGION_INVALID);
        assertError(() -> ListingRules.region(PROVINCE, null), ListingErrorCode.LISTING_REGION_INVALID);
        assertError(() -> ListingRules.region(CITY, null), ListingErrorCode.LISTING_REGION_INVALID);
        assertError(() -> ListingRules.region(new RegionFacts("320200", "无锡市", Level.CITY, "320000", false),
                PROVINCE), ListingErrorCode.LISTING_REGION_INVALID);
        assertError(() -> ListingRules.region(CITY,
                new RegionFacts("320000", "江苏省", Level.PROVINCE, null, false)),
                ListingErrorCode.LISTING_REGION_INVALID);
        assertError(() -> ListingRules.region(new RegionFacts("320205", "锡山区", Level.OTHER, "320200", true), CITY),
                ListingErrorCode.LISTING_REGION_INVALID);
    }

    @Test
    void 代理品牌_可以不选_选了的要存在_启用_不重复_最多三十个() {
        Map<String, BrandFacts> found = Map.of("B1", new BrandFacts("B1", "沙钢", true), "B2",
                new BrandFacts("B2", "停用的", false));

        assertThat(ListingRules.brands(brands(), found)).isEmpty();
        assertThat(ListingRules.brands(brands("B1"), found)).containsExactly("B1");
        assertError(() -> ListingRules.brands(brands("B1", "B1"), found), ListingErrorCode.LISTING_BRAND_INVALID);
        assertError(() -> ListingRules.brands(brands("B2"), found), ListingErrorCode.LISTING_BRAND_INVALID);
        assertError(() -> ListingRules.brands(brands("B9"), found), ListingErrorCode.LISTING_BRAND_INVALID);
        String[] many = new String[ListingRules.MAX_BRANDS + 1];
        for (int i = 0; i < many.length; i++) {
            many[i] = "B" + (100 + i);
        }
        assertError(() -> ListingRules.brands(brands(many), found), ListingErrorCode.LISTING_BRAND_INVALID);
    }

    @Test
    void 数据覆盖声明必填_六种说法照原型() {
        assertError(() -> ListingRules.coverage(new ProfileSubmission("320200", List.of(), List.of(), null, null,
                null)), CommonErrorCode.REQUIRED_FIELD_MISSING);
        assertThat(Arrays.stream(ListingCoverage.values()).map(ListingCoverage::label).toList()).containsExactly(
                "全量上传", "部分上传：仅主营大类", "部分上传：指定仓库", "部分上传：指定品牌", "部分上传：仅主营大类、指定仓库",
                "部分上传：仅主营大类、指定品牌");
    }

    @Test
    void 确认框没有勾_不行() {
        ListingRules.requireConfirmed(true);
        assertError(() -> ListingRules.requireConfirmed(false), ListingErrorCode.LISTING_CONFIRM_REQUIRED);
    }

    // ------------------------------------------------------------ 辅助

    private static ProfileSubmission submission(List<DeclaredCategory> categories) {
        return new ProfileSubmission("320200", categories, List.of(), null, null, ListingCoverage.FULL);
    }

    private static Map<String, CategoryAcceptance> found(ProfileSubmission submission) {
        return CATALOG.lookup(ListingRules.categoryCodes(submission));
    }

    private static List<DeclaredCategory> categories(DeclaredCategory... declared) {
        ProfileSubmission submission = submission(Arrays.asList(declared));
        return ListingRules.categories(submission, found(submission));
    }

    private static void scaleBands(SteelScaleBand steel, NonSteelBand nonSteel, String... codes) {
        ProfileSubmission submission = new ProfileSubmission("320200", List.of(), List.of(), steel, nonSteel,
                ListingCoverage.FULL);
        ListingRules.scaleBands(submission, CATALOG.lookup(List.of(codes)).values(), NonSteelScaleBands.DEFAULT);
    }

    private static ProfileSubmission brands(String... codes) {
        return new ProfileSubmission("320200", List.of(), Arrays.asList(codes), null, null, ListingCoverage.FULL);
    }
}
