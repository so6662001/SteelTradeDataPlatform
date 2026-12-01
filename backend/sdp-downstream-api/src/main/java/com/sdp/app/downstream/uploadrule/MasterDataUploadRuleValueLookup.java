package com.sdp.app.downstream.uploadrule;

import com.sdp.access.rule.UploadRuleDim;
import com.sdp.access.rule.UploadRuleValueLookup;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.CategoryFacts;
import com.sdp.masterdata.mill.Brand;
import com.sdp.masterdata.mill.BrandNameQueries;
import com.sdp.masterdata.region.Region;
import com.sdp.masterdata.region.RegionDirectory;
import com.sdp.masterdata.region.RegionView;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;

/**
 * 上传条件里的取值问主数据认不认得。核对得了的是这个应用的数据库账号读得到的三样：
 * <ul>
 *   <li>大类：取值是大类编码，问品类树（{@link CategoryDirectory}）。停用的、不在受理范围内的也认：规则里留着它没有害处；</li>
 *   <li>品牌：取值是品牌编码，也就是品牌标识的十进制写法（开放接口的品牌字典、画像里的代理品牌都是这个写法），
 *       问品牌字典（{@link BrandNameQueries}）。标准值“无品牌”、停用的品牌也认；</li>
 *   <li>仓库所在地、流向地：取值是 6 位行政区划代码，问行政区划（{@link RegionDirectory}），名称用带上级的全称。</li>
 * </ul>
 * 品名、材质核对不了：这个应用的数据库账号读不到品名表和材质表（T-M2-04 没有为这个加授权），这两个维度的取值照存，
 * 名称用页面带来的。
 *
 * <p>主数据的服务用到时才取：这样这个 Bean 不要求主数据模块先装配好。只读，每次是按编码的批量点查。
 */
final class MasterDataUploadRuleValueLookup implements UploadRuleValueLookup {

    private final ObjectProvider<CategoryDirectory> categories;
    private final ObjectProvider<BrandNameQueries> brands;
    private final ObjectProvider<RegionDirectory> regions;

    MasterDataUploadRuleValueLookup(ObjectProvider<CategoryDirectory> categories,
            ObjectProvider<BrandNameQueries> brands, ObjectProvider<RegionDirectory> regions) {
        this.categories = categories;
        this.brands = brands;
        this.regions = regions;
    }

    @Override
    public Optional<Map<String, String>> known(UploadRuleDim dim, Collection<String> values) {
        return switch (dim) {
            case CATEGORY -> Optional.of(categoryNames(values));
            case MILL -> Optional.of(brandNames(values));
            case WAREHOUSE_REGION, DEST_REGION -> Optional.of(regionNames(values));
            default -> Optional.empty();
        };
    }

    private Map<String, String> categoryNames(Collection<String> codes) {
        Map<String, String> names = new LinkedHashMap<>();
        if (!codes.isEmpty()) {
            Map<String, CategoryFacts> found = categories.getObject().lookup(codes);
            found.forEach((code, category) -> names.put(code, category.name()));
        }
        return names;
    }

    private Map<String, String> brandNames(Collection<String> codes) {
        Set<Long> brandIds = new LinkedHashSet<>();
        for (String code : codes) {
            Long brandId = brandIdOf(code);
            if (brandId != null) {
                brandIds.add(brandId);
            }
        }
        Map<String, String> names = new LinkedHashMap<>();
        List<Long> ids = new ArrayList<>(brandIds);
        for (int from = 0; from < ids.size(); from += BrandNameQueries.MAX_BATCH) {
            Map<Long, Brand> found = brands.getObject()
                    .find(ids.subList(from, Math.min(ids.size(), from + BrandNameQueries.MAX_BATCH)));
            found.values().forEach(brand -> names.put(String.valueOf(brand.brandId()), brand.name()));
        }
        return names;
    }

    private Map<String, String> regionNames(Collection<String> codes) {
        Map<String, String> names = new LinkedHashMap<>();
        if (!codes.isEmpty()) {
            RegionDirectory directory = regions.getObject();
            List<Region> found = new ArrayList<>(directory.findAll(codes).values());
            RegionView.of(found, directory).forEach(view -> names.put(view.region().code(), view.fullName()));
        }
        return names;
    }

    /** 品牌编码是正整数的规范写法（没有前导零、正负号）；别的写法一律当作不认得，不去查库。 */
    private static Long brandIdOf(String code) {
        if (code == null || code.isEmpty() || code.length() > 18 || code.charAt(0) == '0'
                || !code.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return null;
        }
        return Long.valueOf(code);
    }
}
