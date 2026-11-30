package com.sdp.enterprise.listing;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.enterprise.admission.CategoryAcceptance;
import com.sdp.enterprise.admission.DeclaredCategory;
import com.sdp.enterprise.listing.ListingBrandLookup.BrandFacts;
import com.sdp.enterprise.listing.ListingRegionLookup.Level;
import com.sdp.enterprise.listing.ListingRegionLookup.RegionFacts;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 上架方式和画像的内容规则（DN-02、DN-03、DN-129、DN-130）。只有判断，不读写库；要用的字典内容由调用方查好传进来。
 */
public final class ListingRules {

    /** “只对指定厂家可见”的名单最多几家。 */
    public static final int MAX_TARGETS = 200;

    /** 一版画像最多申报几个经营大类、选几个代理品牌。 */
    public static final int MAX_CATEGORIES = 50;
    public static final int MAX_BRANDS = 30;

    private ListingRules() {
    }

    /** 申请上架、已上架时换方式：必须是一种“在名录里”的方式。不是报 3774。 */
    public static void requireListedMode(ListingMode mode) {
        if (mode == null || !mode.listed()) {
            throw new BizException(ListingErrorCode.LISTING_MODE_INVALID);
        }
    }

    /**
     * 核对“只对指定厂家可见”的名单：这种方式必须给、至少一家、最多 {@link #MAX_TARGETS} 家；别的方式不能给。不对报 3775。
     *
     * @return 去掉重复以后的名单，保持给的顺序；别的方式是空的
     */
    public static List<Long> targets(ListingMode mode, Collection<Long> targetBuyerIds) {
        Set<Long> unique = new LinkedHashSet<>();
        if (targetBuyerIds != null) {
            for (Long buyerId : targetBuyerIds) {
                if (buyerId == null || buyerId <= 0) {
                    throw new BizException(ListingErrorCode.LISTING_TARGET_INVALID);
                }
                unique.add(buyerId);
            }
        }
        boolean designated = mode == ListingMode.DESIGNATED;
        if (designated == unique.isEmpty() || unique.size() > MAX_TARGETS) {
            throw new BizException(ListingErrorCode.LISTING_TARGET_INVALID);
        }
        return List.copyOf(unique);
    }

    /** 申报的大类的编码，去掉空的。给调用方拿去查品类。 */
    public static Set<String> categoryCodes(ProfileSubmission submission) {
        Set<String> codes = new LinkedHashSet<>();
        for (DeclaredCategory category : submission.categories()) {
            if (category != null && category.categoryCode() != null) {
                codes.add(category.categoryCode());
            }
        }
        return codes;
    }

    /**
     * 核对经营大类（DN-129）：至少一个、不重复、每个都存在、启用而且在受理范围内（3777）；正好标了一个主营（3778）。
     *
     * @param found 这些大类在品类里的情况
     * @return 整理以后的清单：主营的排在最前面，其余保持给的顺序
     */
    public static List<DeclaredCategory> categories(ProfileSubmission submission,
            Map<String, CategoryAcceptance> found) {
        List<DeclaredCategory> declared = submission.categories();
        if (declared.isEmpty() || declared.size() > MAX_CATEGORIES) {
            throw new BizException(ListingErrorCode.LISTING_CATEGORY_INVALID);
        }
        Set<String> seen = new LinkedHashSet<>();
        List<DeclaredCategory> ordered = new ArrayList<>();
        int mains = 0;
        for (DeclaredCategory category : declared) {
            if (category == null || category.categoryCode() == null || !seen.add(category.categoryCode())) {
                throw new BizException(ListingErrorCode.LISTING_CATEGORY_INVALID);
            }
            CategoryAcceptance acceptance = found.get(category.categoryCode());
            if (acceptance == null || !acceptance.declarable() || !acceptance.accepted()) {
                throw new BizException(ListingErrorCode.LISTING_CATEGORY_INVALID);
            }
            if (category.main()) {
                mains++;
                ordered.add(0, category);
            } else {
                ordered.add(category);
            }
        }
        if (mains != 1) {
            throw new BizException(ListingErrorCode.LISTING_MAIN_CATEGORY_INVALID);
        }
        return ordered;
    }

    /**
     * 核对规模档（DN-130）：钢材、非钢材两项分开申报，申报了那一类大类的必填，没有申报的不能填；
     * 非钢材的档要和现行的某一档一模一样。不对报 3779。
     */
    public static void scaleBands(ProfileSubmission submission, Collection<CategoryAcceptance> declared,
            NonSteelScaleBands current) {
        boolean steel = declared.stream().anyMatch(CategoryAcceptance::steel);
        boolean nonSteel = declared.stream().anyMatch(category -> !category.steel());
        if (steel != (submission.steelScaleBand() != null) || nonSteel != (submission.nonSteelBand() != null)) {
            throw new BizException(ListingErrorCode.LISTING_SCALE_BAND_INVALID);
        }
        if (nonSteel && !current.contains(submission.nonSteelBand())) {
            throw new BizException(ListingErrorCode.LISTING_SCALE_BAND_INVALID);
        }
    }

    /**
     * 核对所在地：要选到市，市和它所在的省都存在而且启用。不对报 3780。
     *
     * @param city     画像里填的那个代码查到的行政区划；没有查到传 null
     * @param province 它的上级；没有查到传 null
     */
    public static void region(RegionFacts city, RegionFacts province) {
        if (city == null || city.level() != Level.CITY || !city.enabled() || province == null
                || province.level() != Level.PROVINCE || !province.enabled()) {
            throw new BizException(ListingErrorCode.LISTING_REGION_INVALID);
        }
    }

    /**
     * 核对代理品牌：可以不选；选了的不重复、最多 {@link #MAX_BRANDS} 个、都存在而且启用。不对报 3781。
     *
     * @return 去掉重复检查以后的清单，保持给的顺序
     */
    public static List<String> brands(ProfileSubmission submission, Map<String, BrandFacts> found) {
        List<String> codes = submission.brandCodes();
        if (codes.size() > MAX_BRANDS || new LinkedHashSet<>(codes).size() != codes.size()) {
            throw new BizException(ListingErrorCode.LISTING_BRAND_INVALID);
        }
        for (String code : codes) {
            BrandFacts brand = code == null ? null : found.get(code);
            if (brand == null || !brand.enabled()) {
                throw new BizException(ListingErrorCode.LISTING_BRAND_INVALID);
            }
        }
        return codes;
    }

    /** 数据覆盖声明必填。 */
    public static void coverage(ProfileSubmission submission) {
        if (submission.coverage() == null) {
            throw new BizException(CommonErrorCode.REQUIRED_FIELD_MISSING, "数据覆盖声明必填");
        }
    }

    /** 两个确认框都要勾（3776）。 */
    public static void requireConfirmed(boolean ticked) {
        if (!ticked) {
            throw new BizException(ListingErrorCode.LISTING_CONFIRM_REQUIRED);
        }
    }
}
