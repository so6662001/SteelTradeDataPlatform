package com.sdp.enterprise.listing;

import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.listing.ListingBrandLookup.BrandFacts;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 一家企业的上架情况，名称都配好了，给页面用。
 *
 * @param listing        上架记录；还没有选过上架方式的企业是 {@link Listing#notListed}
 * @param targets        “只对指定厂家可见”的名单（待审核时是申请的名单）；别的方式是空的
 * @param profile        现行的画像；还没有通过过审核时为 null
 * @param pendingProfile 随上架申请等待审核的画像；不在待审核时为 null
 * @param retiring       已经从申报里去掉、但还没有到失效时间的经营大类
 * @param anonymousMask  匿名编号打码以后的样子；没有上架时为 null
 */
public record ListingView(Listing listing, List<Buyer> targets, ProfileView profile, ProfileView pendingProfile,
        List<RetiringCategory> retiring, String anonymousMask) {

    public ListingView {
        targets = List.copyOf(targets);
        retiring = List.copyOf(retiring);
    }

    /**
     * 一版画像，名称都配好了。
     *
     * @param profile             画像
     * @param region              所在地
     * @param categories          申报的经营大类，主营的在最前面
     * @param brands              代理品牌；字典里已经查不到的只有编码（名称就是编码）
     * @param nonSteelBand        规模档（非钢材）：整个落在现行某一档里的是现行的那一档，否则是申报时的原样；没有申报时为 null
     * @param nonSteelBandCurrent 上面这一档是不是现行分界值下的一档；不是的话企业须重新选择
     */
    public record ProfileView(ListingProfile profile, RegionView region, List<CategoryView> categories,
            List<BrandFacts> brands, NonSteelBand nonSteelBand, boolean nonSteelBandCurrent) {

        public ProfileView {
            categories = List.copyOf(categories);
            brands = List.copyOf(brands);
        }

        public CategoryView mainCategory() {
            return categories.get(0);
        }
    }

    /**
     * 所在地，到市。字典里查不到时名称就是代码。
     *
     * @param area 所在的大区
     */
    public record RegionView(String provinceCode, String provinceName, String cityCode, String cityName,
            String area) {
    }

    /** 画像里的一个经营大类。品类里已经查不到时名称就是编码。 */
    public record CategoryView(String categoryCode, String name, boolean steel, boolean main) {
    }

    /** 已经去掉、还没有到失效时间的经营大类。 */
    public record RetiringCategory(String categoryCode, String name, LocalDateTime effectiveTo) {
    }
}
