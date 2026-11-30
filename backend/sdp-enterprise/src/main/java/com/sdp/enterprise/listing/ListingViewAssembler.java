package com.sdp.enterprise.listing;

import com.sdp.enterprise.admission.AcceptedCategoryLookup;
import com.sdp.enterprise.admission.CategoryAcceptance;
import com.sdp.enterprise.admission.DeclaredCategory;
import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.listing.ListingBrandLookup.BrandFacts;
import com.sdp.enterprise.listing.ListingRegionLookup.RegionFacts;
import com.sdp.enterprise.listing.ListingView.CategoryView;
import com.sdp.enterprise.listing.ListingView.ProfileView;
import com.sdp.enterprise.listing.ListingView.RegionView;
import com.sdp.enterprise.listing.ListingView.RetiringCategory;
import com.sdp.enterprise.listing.persistence.biz.JdbcDeclarationStore;
import com.sdp.enterprise.listing.persistence.biz.JdbcListingStore;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 把上架记录、画像和各个字典里的名称拼成给页面用的样子。企业自己看和运营看用的是同一套拼法。
 * 字典都是现查的：大类、行政区划、品牌改了名，页面上跟着变。
 */
public class ListingViewAssembler {

    private final JdbcListingStore listings;
    private final JdbcDeclarationStore declarations;
    private final BuyerQueries buyers;
    private final AcceptedCategoryLookup categories;
    private final ListingRegionLookup regions;
    private final ListingBrandLookup brands;
    private final ScaleBandSource scaleBands;

    public ListingViewAssembler(JdbcListingStore listings, JdbcDeclarationStore declarations, BuyerQueries buyers,
            AcceptedCategoryLookup categories, ListingRegionLookup regions, ListingBrandLookup brands,
            ScaleBandSource scaleBands) {
        this.listings = listings;
        this.declarations = declarations;
        this.buyers = buyers;
        this.categories = categories;
        this.regions = regions;
        this.brands = brands;
        this.scaleBands = scaleBands;
    }

    /** 一家企业的上架情况。 */
    public ListingView view(Listing listing, LocalDateTime now) {
        long enterpriseId = listing.enterpriseId();
        ListingProfile current = listing.profileVersion() == 0 ? null
                : listings.findProfile(enterpriseId, listing.profileVersion()).orElse(null);
        ListingProfile pending = listing.pendingProfileVersion() == null ? null
                : listings.findProfile(enterpriseId, listing.pendingProfileVersion()).orElse(null);
        List<ListingProfile> both = new ArrayList<>();
        if (current != null) {
            both.add(current);
        }
        if (pending != null) {
            both.add(pending);
        }
        List<CategoryDeclaration> effective = listing.stored() ? declarations.effectiveAt(enterpriseId, now)
                : List.of();
        Set<String> codes = new LinkedHashSet<>();
        both.forEach(profile -> codes.addAll(profile.categoryCodes()));
        effective.forEach(declaration -> codes.add(declaration.categoryCode()));
        Dictionaries dictionaries = dictionaries(both, codes);

        ProfileView currentView = current == null ? null : dictionaries.profile(current);
        ProfileView pendingView = pending == null ? null : dictionaries.profile(pending);
        List<RetiringCategory> retiring = new ArrayList<>();
        if (current != null && listing.listed()) {
            Set<String> declared = new HashSet<>(current.categoryCodes());
            effective.stream().filter(row -> !declared.contains(row.categoryCode()) && row.effectiveTo() != null)
                    .sorted(Comparator.comparing(CategoryDeclaration::categoryCode))
                    .forEach(row -> retiring.add(new RetiringCategory(row.categoryCode(),
                            dictionaries.categoryName(row.categoryCode()), row.effectiveTo())));
        }
        List<Long> targetIds = listing.stored() ? listings.targets(enterpriseId) : List.of();
        List<Buyer> targets = targetIds.isEmpty() ? List.of() : buyers.findByIds(targetIds).stream()
                .sorted(Comparator.comparingLong(Buyer::buyerId)).toList();
        String mask = listing.listed() && currentView != null
                ? AnonymousCodes.masked(currentView.region().area(), AnonymousCodes.abbreviation(
                        currentView.mainCategory().categoryCode(), currentView.mainCategory().name()))
                : null;
        return new ListingView(listing, targets, currentView, pendingView, retiring, mask);
    }

    /** 一批画像各自配上名称；字典一次问完。 */
    public Map<Long, ProfileView> profiles(Collection<ListingProfile> profiles) {
        Set<String> codes = new LinkedHashSet<>();
        profiles.forEach(profile -> codes.addAll(profile.categoryCodes()));
        Dictionaries dictionaries = dictionaries(profiles, codes);
        Map<Long, ProfileView> views = new java.util.LinkedHashMap<>();
        for (ListingProfile profile : profiles) {
            views.put(profile.enterpriseId(), dictionaries.profile(profile));
        }
        return views;
    }

    /** 一组大类编码的名称；品类里没有的名称就是编码。 */
    public Map<String, CategoryAcceptance> categoriesOf(Collection<String> categoryCodes) {
        return categoryCodes.isEmpty() ? Map.of() : categories.lookup(new LinkedHashSet<>(categoryCodes));
    }

    private Dictionaries dictionaries(Collection<ListingProfile> profiles, Set<String> categoryCodes) {
        Set<String> regionCodes = new LinkedHashSet<>();
        Set<String> brandCodes = new LinkedHashSet<>();
        for (ListingProfile profile : profiles) {
            regionCodes.add(profile.provinceCode());
            regionCodes.add(profile.cityCode());
            brandCodes.addAll(profile.brandCodes());
        }
        return new Dictionaries(categoryCodes.isEmpty() ? Map.of() : categories.lookup(categoryCodes),
                regionCodes.isEmpty() ? Map.of() : regions.findAll(regionCodes),
                brandCodes.isEmpty() ? Map.of() : brands.lookup(brandCodes), scaleBands.current().bands());
    }

    /** 一次查好的字典内容。 */
    private record Dictionaries(Map<String, CategoryAcceptance> categories, Map<String, RegionFacts> regions,
            Map<String, BrandFacts> brands, NonSteelScaleBands bands) {

        ProfileView profile(ListingProfile profile) {
            List<CategoryView> categoryViews = new ArrayList<>();
            for (DeclaredCategory category : profile.categories()) {
                CategoryAcceptance found = categories.get(category.categoryCode());
                categoryViews.add(new CategoryView(category.categoryCode(),
                        found == null ? category.categoryCode() : found.name(), found != null && found.steel(),
                        category.main()));
            }
            List<BrandFacts> brandViews = new ArrayList<>();
            for (String code : profile.brandCodes()) {
                BrandFacts found = brands.get(code);
                brandViews.add(found == null ? new BrandFacts(code, code, false) : found);
            }
            NonSteelBand declared = profile.nonSteelBand();
            Optional<NonSteelBand> resolved = declared == null ? Optional.empty() : bands.resolve(declared);
            return new ProfileView(profile, region(profile), categoryViews, brandViews,
                    resolved.orElse(declared), declared != null && resolved.isPresent());
        }

        String categoryName(String code) {
            CategoryAcceptance found = categories.get(code);
            return found == null ? code : found.name();
        }

        private RegionView region(ListingProfile profile) {
            RegionFacts province = regions.get(profile.provinceCode());
            RegionFacts city = regions.get(profile.cityCode());
            return new RegionView(profile.provinceCode(), province == null ? profile.provinceCode() : province.name(),
                    profile.cityCode(), city == null ? profile.cityCode() : city.name(),
                    ListingAreas.areaOf(profile.provinceCode()));
        }
    }
}
