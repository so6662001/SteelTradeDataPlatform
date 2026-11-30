package com.sdp.masterdata.category;

import com.sdp.masterdata.category.persistence.biz.JdbcCategoryStore;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link CategoryDirectory} 的实现：每次都查业务库，在程序里把大类、品名、模板拼起来。
 */
public class DefaultCategoryDirectory implements CategoryDirectory {

    private static final Comparator<Product> PRODUCT_ORDER = Comparator.comparing(Product::longTail)
            .thenComparingInt(Product::sortNo).thenComparingLong(Product::productId);

    private final JdbcCategoryStore store;

    public DefaultCategoryDirectory(JdbcCategoryStore store) {
        this.store = store;
    }

    @Override
    public Map<String, CategoryFacts> lookup(Collection<String> categoryCodes) {
        List<String> codes = categoryCodes == null ? List.of()
                : categoryCodes.stream().filter(CategoryRules::isCategoryCode).distinct().toList();
        Map<String, CategoryFacts> found = new LinkedHashMap<>();
        if (codes.isEmpty()) {
            return found;
        }
        for (Category category : store.findCategoriesByCodes(codes)) {
            found.put(category.code(), CategoryFacts.of(category));
        }
        return found;
    }

    @Override
    public List<CategoryFacts> categories() {
        return store.allCategories().stream().map(CategoryFacts::of).toList();
    }

    @Override
    public CategoryTree tree() {
        Map<Long, DimensionTemplate> templates = templatesById();
        Map<Long, List<Product>> byCategory = new HashMap<>();
        for (Product product : store.allProducts()) {
            byCategory.computeIfAbsent(product.categoryId(), id -> new ArrayList<>()).add(product);
        }
        List<CategoryNode> nodes = new ArrayList<>();
        for (Category category : store.allCategories()) {
            List<Product> products = byCategory.getOrDefault(category.categoryId(), new ArrayList<>());
            products.sort(PRODUCT_ORDER);
            nodes.add(new CategoryNode(category,
                    products.stream().map(p -> new ProductNode(p, templateOf(templates, p))).toList()));
        }
        return new CategoryTree(nodes);
    }

    @Override
    public Optional<ProductInfo> product(long productId) {
        return store.findProduct(productId).map(product -> {
            Category category = store.findCategory(product.categoryId()).orElseThrow(
                    () -> new IllegalStateException("品名 " + productId + " 所属的大类不存在"));
            return new ProductInfo(product, category, templateOf(templatesById(), product));
        });
    }

    @Override
    public List<DimensionTemplate> templates() {
        return store.templates();
    }

    @Override
    public Optional<UnitMatch> matchUnit(long productId, String uploadUnit) {
        return store.findProduct(productId).map(product -> CategoryRules.matchUnit(product,
                product.quantityUnit() == null ? List.of() : store.conversionsOf(productId), uploadUnit));
    }

    @Override
    public Optional<CompatCheck> checkCompat(long productId, String materialCode) {
        return store.findProduct(productId).map(product -> CategoryRules.checkCompat(
                store.compatRulesOf(productId, CategoryRules.clean(materialCode))));
    }

    private Map<Long, DimensionTemplate> templatesById() {
        Map<Long, DimensionTemplate> byId = new HashMap<>();
        store.templates().forEach(t -> byId.put(t.templateId(), t));
        return byId;
    }

    private static DimensionTemplate templateOf(Map<Long, DimensionTemplate> templates, Product product) {
        DimensionTemplate template = templates.get(product.templateId());
        if (template == null) {
            throw new IllegalStateException("品名 " + product.productId() + " 指到的统计维度模板不存在");
        }
        return template;
    }
}
