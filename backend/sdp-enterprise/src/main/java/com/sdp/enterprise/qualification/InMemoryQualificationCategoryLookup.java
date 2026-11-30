package com.sdp.enterprise.qualification;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 放在内存里的大类和品名清单。品类树没有接进来的应用、单元测试用它。
 */
public final class InMemoryQualificationCategoryLookup implements QualificationCategoryLookup {

    private final Map<String, CategoryOption> categories = new LinkedHashMap<>();

    public InMemoryQualificationCategoryLookup(Collection<CategoryOption> categories) {
        categories.forEach(category -> this.categories.put(category.code(), category));
    }

    /**
     * 照品类树初始内容抄的固定清单：九个大类（八个钢材、一个非钢材），每个大类两三个品名，编码和标识与初始的品类树相同。
     * 只在品类树没有接进来时兜底；正式运行由应用接到品类树。
     */
    public static InMemoryQualificationCategoryLookup prototypeCatalog() {
        List<CategoryOption> list = new ArrayList<>();
        list.add(category("CONSTRUCTION_STEEL", "建筑钢材", true, 700101, "螺纹钢", 700102, "盘螺", 700103, "高线"));
        list.add(category("HOT_ROLLED_COIL", "热轧板卷", true, 700201, "热轧卷板", 700202, "热轧带钢"));
        list.add(category("MEDIUM_PLATE", "中厚板", true, 700301, "普碳中厚板", 700302, "低合金中厚板"));
        list.add(category("COLD_ROLLED_COATED", "冷轧及涂镀", true, 700401, "冷轧卷板", 700402, "镀锌板卷"));
        list.add(category("PIPE", "管材", true, 700501, "焊管", 700502, "镀锌管", 700503, "无缝管"));
        list.add(category("SECTION_STEEL", "型钢", true, 700601, "H 型钢", 700602, "工字钢"));
        list.add(category("SPECIAL_STEEL", "优特钢", true, 700701, "碳结钢", 700702, "合结钢"));
        list.add(category("STAINLESS_STEEL", "不锈钢", true, 700801, "不锈钢冷轧卷板", 700802, "不锈钢热轧卷板"));
        list.add(category("AUX_MATERIAL", "配套辅材", false, 700901, "钢筋连接套筒", 700902, "脚手架扣件"));
        return new InMemoryQualificationCategoryLookup(list);
    }

    /** 造一个启用的、在受理范围内的大类。后面依次给品名标识、品名。 */
    public static CategoryOption category(String code, String name, boolean steel, Object... products) {
        List<ProductOption> options = new ArrayList<>();
        for (int i = 0; i + 1 < products.length; i += 2) {
            options.add(new ProductOption(((Number) products[i]).longValue(), (String) products[i + 1], true));
        }
        return new CategoryOption(code, name, true, true, steel, options);
    }

    @Override
    public List<CategoryOption> declarable() {
        return categories.values().stream().filter(CategoryOption::enabled)
                .map(category -> new CategoryOption(category.code(), category.name(), true, category.accepted(),
                        category.steel(), category.products().stream().filter(ProductOption::enabled).toList()))
                .toList();
    }

    @Override
    public Map<String, CategoryOption> lookup(Collection<String> categoryCodes) {
        Map<String, CategoryOption> found = new LinkedHashMap<>();
        if (categoryCodes == null) {
            return found;
        }
        for (String code : categoryCodes) {
            CategoryOption category = categories.get(code);
            if (category != null) {
                found.put(code, category);
            }
        }
        return found;
    }
}
