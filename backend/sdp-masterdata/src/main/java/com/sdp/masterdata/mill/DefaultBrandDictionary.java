package com.sdp.masterdata.mill;

import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.material.MatchText;
import com.sdp.masterdata.material.MaterialRules;
import com.sdp.masterdata.mill.persistence.biz.JdbcMillStore;
import com.sdp.masterdata.mill.persistence.biz.JdbcMillStore.BrandWord;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * {@link BrandDictionary} 的实现，直接查业务库；资格大类问 {@link QualifiedCategoryLookup}。
 */
public class DefaultBrandDictionary implements BrandDictionary {

    private final JdbcMillStore store;
    private final QualifiedCategoryLookup qualifications;

    public DefaultBrandDictionary(JdbcMillStore store, QualifiedCategoryLookup qualifications) {
        this.store = store;
        this.qualifications = qualifications;
    }

    @Override
    public Optional<BrandMatch> resolve(String categoryCode, String reported) {
        if (reported == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(resolveAll(categoryCode, List.of(reported)).get(reported));
    }

    @Override
    public Map<String, BrandMatch> resolveAll(String categoryCode, Collection<String> reported) {
        Map<String, String> normOf = new LinkedHashMap<>();
        for (String text : reported) {
            String norm = MatchText.normalize(text);
            if (text != null && !norm.isEmpty() && norm.length() <= MaterialRules.MAX_WORD_LENGTH) {
                normOf.put(text, norm);
            }
        }
        if (normOf.size() > MAX_BATCH) {
            throw new IllegalArgumentException("一次最多归 " + MAX_BATCH + " 个写法");
        }
        if (categoryCode == null || categoryCode.isBlank() || normOf.isEmpty()) {
            return Map.of();
        }
        Map<String, Long> brandOfNorm = store.findWords(categoryCode, new LinkedHashSet<>(normOf.values())).stream()
                .collect(Collectors.toMap(BrandWord::norm, BrandWord::brandId));
        Map<Long, Brand> brands = new HashMap<>();
        for (Brand brand : store.findBrands(new LinkedHashSet<>(brandOfNorm.values()))) {
            if (brand.enabled()) {
                brands.put(brand.brandId(), brand);
            }
        }
        Map<Long, Mill> mills = millsOf(brands.values());
        Map<String, BrandMatch> result = new LinkedHashMap<>();
        normOf.forEach((text, norm) -> {
            Brand brand = brands.get(brandOfNorm.get(norm));
            if (brand != null) {
                Mill mill = brand.millId() == null ? null : mills.get(brand.millId());
                result.put(text, new BrandMatch(brand.brandId(), brand.name(), brand.millId(),
                        mill == null ? null : mill.name(), brand.standardValue()));
            }
        });
        return result;
    }

    @Override
    public boolean isOwnBrand(Collection<Long> enterpriseIds, long brandId, String categoryCode) {
        Set<Long> enterprises = positive(enterpriseIds);
        if (enterprises.isEmpty() || categoryCode == null) {
            return false;
        }
        Optional<Brand> brand = store.findBrand(brandId);
        // 先看不用再查库的条件，都过了再去问资格
        if (brand.isEmpty() || !brand.get().enabled() || brand.get().standardValue() || !brand.get().linked()
                || !enterprises.contains(brand.get().ownerEnterpriseId())) {
            return false;
        }
        Set<String> brandCategories = Set.copyOf(store.categoriesOf(List.of(brandId)).getOrDefault(brandId, List.of()));
        return MillRules.ownBrand(brand.get(), brandCategories, enterprises, qualifiedOf(enterprises), categoryCode);
    }

    @Override
    public Set<Long> ownBrandIds(Collection<Long> enterpriseIds, String categoryCode) {
        Set<Long> enterprises = positive(enterpriseIds);
        if (enterprises.isEmpty() || categoryCode == null) {
            return Set.of();
        }
        Set<String> qualified = qualifiedOf(enterprises);
        if (!qualified.contains(categoryCode)) {
            return Set.of();
        }
        List<Brand> owned = store.brandsOwnedBy(enterprises);
        if (owned.isEmpty()) {
            return Set.of();
        }
        Map<Long, List<String>> categories = store.categoriesOf(owned.stream().map(Brand::brandId).toList());
        Set<Long> result = new TreeSet<>();
        for (Brand brand : owned) {
            Set<String> brandCategories = Set.copyOf(categories.getOrDefault(brand.brandId(), List.of()));
            if (MillRules.ownBrand(brand, brandCategories, enterprises, qualified, categoryCode)) {
                result.add(brand.brandId());
            }
        }
        return result;
    }

    @Override
    public Optional<BrandView> find(long brandId) {
        return store.findBrand(brandId).map(brand -> views(List.of(brand)).get(0));
    }

    @Override
    public KeysetPage<BrandView> page(String categoryCode, String cursor, int pageSize) {
        if (categoryCode == null) {
            KeysetPage<Brand> page = store.pageBrands(cursor, pageSize);
            return new KeysetPage<>(views(page.items()), page.nextCursor());
        }
        KeysetPage<Long> ids = store.pageBrandIdsOfCategory(categoryCode, cursor, pageSize);
        return new KeysetPage<>(views(store.findBrands(ids.items())), ids.nextCursor());
    }

    /** 给一批品牌配上生产厂家、适用的大类和别名。 */
    private List<BrandView> views(List<Brand> brands) {
        if (brands.isEmpty()) {
            return List.of();
        }
        List<Long> brandIds = brands.stream().map(Brand::brandId).toList();
        Map<Long, Mill> mills = millsOf(brands);
        Map<Long, List<String>> categories = store.categoriesOf(brandIds);
        // 一个别名在每个适用的大类里各有一行，这里只留一份，按第一次出现的先后
        Map<Long, Map<String, String>> aliases = new HashMap<>();
        for (BrandWord word : store.wordsOf(brandIds)) {
            if (!word.name()) {
                aliases.computeIfAbsent(word.brandId(), id -> new LinkedHashMap<>()).putIfAbsent(word.norm(),
                        word.text());
            }
        }
        List<BrandView> views = new ArrayList<>(brands.size());
        for (Brand brand : brands) {
            views.add(new BrandView(brand, brand.millId() == null ? null : mills.get(brand.millId()),
                    categories.getOrDefault(brand.brandId(), List.of()),
                    List.copyOf(aliases.getOrDefault(brand.brandId(), Map.of()).values())));
        }
        return views;
    }

    private Map<Long, Mill> millsOf(Collection<Brand> brands) {
        Set<Long> millIds = brands.stream().map(Brand::millId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Mill> mills = new HashMap<>();
        store.findMills(millIds).forEach(mill -> mills.put(mill.millId(), mill));
        return mills;
    }

    /** 这些企业现在有效的资格大类，合在一起。 */
    private Set<String> qualifiedOf(Set<Long> enterpriseIds) {
        Set<String> qualified = new HashSet<>();
        for (long enterpriseId : enterpriseIds) {
            Set<String> own = qualifications.qualifiedCategoryCodes(enterpriseId);
            if (own != null) {
                qualified.addAll(own);
            }
        }
        return qualified;
    }

    private static Set<Long> positive(Collection<Long> enterpriseIds) {
        Set<Long> result = new LinkedHashSet<>();
        if (enterpriseIds != null) {
            for (Long id : enterpriseIds) {
                if (id != null && id > 0) {
                    result.add(id);
                }
            }
        }
        return result;
    }
}
